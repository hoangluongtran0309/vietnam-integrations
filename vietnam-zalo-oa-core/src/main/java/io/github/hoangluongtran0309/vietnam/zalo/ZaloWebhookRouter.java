package io.github.hoangluongtran0309.vietnam.zalo;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

/** Selects an Official Account and authenticates its webhook before parsing the typed event. */
public final class ZaloWebhookRouter {

    private final ZaloOaRegistry registry;
    private final Map<String, ZaloWebhookVerifier> verifiersByOaId;
    private final ZaloWebhookParser parser;

    /** Creates a router that uses {@link ZaloWebhookVerifier#DEFAULT_TIMESTAMP_TOLERANCE}. */
    public ZaloWebhookRouter(ZaloOaRegistry registry) {
        this(registry, ZaloWebhookVerifier.DEFAULT_TIMESTAMP_TOLERANCE);
    }

    /**
     * Creates a router with its own tolerance for webhook timestamps.
     *
     * @param registry accounts that can receive webhooks; its clock is the current time for the timestamp check
     * @param timestampTolerance largest accepted difference between the webhook timestamp and the clock, in either
     *                           direction; must be positive
     */
    public ZaloWebhookRouter(ZaloOaRegistry registry, Duration timestampTolerance) {
        this.registry = Objects.requireNonNull(registry, "registry");
        Map<String, ZaloWebhookVerifier> verifiers = new LinkedHashMap<>();
        for (ZaloOa account : registry.accounts()) {
            String oaSecretKey = registry.accountConfig(account.alias()).oaSecretKey();
            if (oaSecretKey == null) {
                throw new IllegalArgumentException("Webhook secret is required for Zalo account alias '"
                        + account.alias() + "'");
            }
            verifiers.put(account.oaId(), new ZaloWebhookVerifier(
                    account.appId(), oaSecretKey, registry.clock(), timestampTolerance));
        }
        this.verifiersByOaId = Map.copyOf(verifiers);
        this.parser = new ZaloWebhookParser();
    }

    /**
     * Routes and authenticates the exact request body bytes.
     *
     * @throws ZaloWebhookRejectedException if the request cannot be authenticated or its timestamp is not recent
     * @throws IllegalArgumentException if the body is not a readable webhook
     */
    public ZaloWebhookEvent route(byte[] rawBody, String signatureHeader) {
        AuthenticatedWebhook webhook;
        try {
            webhook = authenticate(rawBody, signatureHeader);
        } catch (ZaloWebhookRejectedException e) {
            ZaloObserverSupport.webhookRejected(registry.observer(), e.reason());
            throw e;
        } catch (IllegalArgumentException e) {
            ZaloObserverSupport.webhookRejected(registry.observer(), ZaloWebhookRejectionReason.MALFORMED_BODY);
            throw e;
        }
        try {
            return parser.parse(webhook.body(), webhook.oaId());
        } catch (IllegalArgumentException e) {
            ZaloObserverSupport.webhookRejected(registry.observer(), ZaloWebhookRejectionReason.UNREADABLE_EVENT);
            throw e;
        }
    }

    private AuthenticatedWebhook authenticate(byte[] rawBody, String signatureHeader) {
        String decodedBody = decodeUtf8(rawBody);
        WebhookEnvelope envelope = envelope(decodedBody);
        ZaloOa account = resolveAccount(envelope);

        if (!account.appId().equals(envelope.appId())) {
            throw new ZaloWebhookRejectedException(ZaloWebhookRejectionReason.APP_ID_MISMATCH,
                    "Webhook app_id does not match the routed Official Account");
        }
        ZaloWebhookVerifier verifier = verifiersByOaId.get(account.oaId());
        if (!verifier.hasValidSignature(decodedBody, envelope.timestamp(), signatureHeader)) {
            throw new ZaloWebhookRejectedException(ZaloWebhookRejectionReason.INVALID_SIGNATURE,
                    "Webhook signature is invalid");
        }
        if (!verifier.isWithinTolerance(envelope.timestamp())) {
            throw new ZaloWebhookRejectedException(ZaloWebhookRejectionReason.TIMESTAMP_OUT_OF_TOLERANCE,
                    "Webhook timestamp is outside the accepted tolerance");
        }
        return new AuthenticatedWebhook(decodedBody, account.oaId());
    }

    private ZaloOa resolveAccount(WebhookEnvelope envelope) {
        if (envelope.oaId() != null) {
            return registry.findByOaId(envelope.oaId())
                    .orElseThrow(() -> new ZaloWebhookRejectedException(ZaloWebhookRejectionReason.UNKNOWN_ACCOUNT,
                            "Webhook Official Account is not configured"));
        }

        // TODO(v0.2): verify OA id nằm ở sender hay recipient cho từng event, và OA Secret Key là theo OA hay
        // theo App — xác nhận bằng capture thật ở WP-2D.1.
        Map<String, ZaloOa> matches = new LinkedHashMap<>();
        addMatch(matches, envelope.senderId());
        addMatch(matches, envelope.recipientId());
        if (matches.size() != 1) {
            throw new ZaloWebhookRejectedException(ZaloWebhookRejectionReason.UNKNOWN_ACCOUNT,
                    "Webhook must match exactly one configured Official Account");
        }
        return matches.values().iterator().next();
    }

    private void addMatch(Map<String, ZaloOa> matches, String candidateOaId) {
        if (candidateOaId != null) {
            registry.findByOaId(candidateOaId).ifPresent(account -> matches.put(account.oaId(), account));
        }
    }

    private static WebhookEnvelope envelope(String rawBody) {
        try {
            JsonElement parsed = JsonParser.parseString(rawBody);
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("Webhook body must be a JSON object");
            }
            JsonObject root = parsed.getAsJsonObject();
            String timestamp = required(root, "timestamp");
            ZaloWebhookVerifier.epochMillis(timestamp);
            return new WebhookEnvelope(
                    required(root, "app_id"), optional(root, "oa_id"),
                    nested(root, "sender", "id"), nested(root, "recipient", "id"), timestamp);
        } catch (JsonParseException | IllegalStateException | UnsupportedOperationException e) {
            throw new IllegalArgumentException("Webhook body is not valid JSON", e);
        }
    }

    private static String nested(JsonObject root, String objectName, String fieldName) {
        JsonElement element = root.get(objectName);
        return element != null && element.isJsonObject() ? optional(element.getAsJsonObject(), fieldName) : null;
    }

    private static String required(JsonObject object, String name) {
        String value = optional(object, name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Webhook body is missing " + name);
        }
        return value;
    }

    private static String optional(JsonObject object, String name) {
        JsonElement value = object.get(name);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    private static String decodeUtf8(byte[] rawBody) {
        Objects.requireNonNull(rawBody, "rawBody");
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(rawBody))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Webhook body is not valid UTF-8", e);
        }
    }

    private record WebhookEnvelope(
            String appId, String oaId, String senderId, String recipientId, String timestamp) {
    }

    private record AuthenticatedWebhook(String body, String oaId) {
    }
}
