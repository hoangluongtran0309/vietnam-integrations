package io.github.hoangluongtran0309.vietnam.zalo;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Verifies the signature and the timestamp of OA webhook events.
 *
 * <p>The {@code X-ZEvent-Signature} value is {@code mac=sha256(appId + rawBody + timestamp + oaSecretKey)}. The
 * signed timestamp must also be close to the current time, so that a captured request cannot be sent again later.
 *
 * <p>A copy sent within the tolerance is still valid. Use a {@link ZaloWebhookDeduplicator} to recognize it.
 */
public class ZaloWebhookVerifier {

    /** Tolerance used when none is given: 5 minutes. */
    public static final Duration DEFAULT_TIMESTAMP_TOLERANCE = Duration.ofMinutes(5);

    private final String appId;
    private final String oaSecretKey;
    private final Clock clock;
    private final Duration timestampTolerance;

    /** Creates a verifier that uses the system clock and {@link #DEFAULT_TIMESTAMP_TOLERANCE}. */
    public ZaloWebhookVerifier(String appId, String oaSecretKey) {
        this(appId, oaSecretKey, Clock.systemUTC(), DEFAULT_TIMESTAMP_TOLERANCE);
    }

    /**
     * Creates a verifier with its own clock and tolerance.
     *
     * @param clock source of the current time
     * @param timestampTolerance largest accepted difference between the webhook timestamp and the clock, in either
     *                           direction; must be positive
     */
    public ZaloWebhookVerifier(String appId, String oaSecretKey, Clock clock, Duration timestampTolerance) {
        this.appId = requireNotBlank(appId, "appId");
        this.oaSecretKey = requireNotBlank(oaSecretKey, "oaSecretKey");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.timestampTolerance = Objects.requireNonNull(timestampTolerance, "timestampTolerance");
        if (timestampTolerance.isZero() || timestampTolerance.isNegative()) {
            throw new IllegalArgumentException("timestampTolerance must be positive");
        }
    }

    /** Verifies the signature and the timestamp of a request body that has already been decoded. */
    public boolean verify(String rawBody, String signatureHeader) {
        Objects.requireNonNull(rawBody, "rawBody");
        return verify(rawBody.getBytes(StandardCharsets.UTF_8), signatureHeader);
    }

    /** Verifies the signature and the timestamp of the exact request body bytes after strict UTF-8 validation. */
    public boolean verify(byte[] rawBody, String signatureHeader) {
        String decodedBody = decodeUtf8(rawBody);
        String timestamp = timestamp(decodedBody);
        return verify(decodedBody, timestamp, signatureHeader);
    }

    /**
     * Verifies a body when its timestamp has already been parsed from the exact same raw body.
     *
     * @return {@code true} if the signature matches and the timestamp is within the tolerance
     * @throws IllegalArgumentException if a correctly signed timestamp is not epoch milliseconds
     */
    public boolean verify(String rawBody, String timestamp, String signatureHeader) {
        return hasValidSignature(rawBody, timestamp, signatureHeader) && isWithinTolerance(timestamp);
    }

    boolean hasValidSignature(String rawBody, String timestamp, String signatureHeader) {
        if (signatureHeader == null) {
            return false;
        }
        String normalized = signatureHeader.toLowerCase(Locale.ROOT);
        String provided = normalized.startsWith("mac=") ? normalized.substring(4) : normalized;
        String expected = sha256Hex(appId + rawBody + timestamp + oaSecretKey);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.US_ASCII),
                provided.getBytes(StandardCharsets.US_ASCII));
    }

    // TODO(v0.4): verify whether a webhook that Zalo sends again keeps its original timestamp. If so, attempts later
    // than the tolerance are rejected; see docs/zalo/README.md.
    boolean isWithinTolerance(String timestamp) {
        Instant sentAt = Instant.ofEpochMilli(epochMillis(timestamp));
        return Duration.between(sentAt, clock.instant()).abs().compareTo(timestampTolerance) <= 0;
    }

    public String timestamp(String rawBody) {
        try {
            JsonElement parsed = JsonParser.parseString(rawBody);
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("Webhook body must be a JSON object");
            }
            JsonObject object = parsed.getAsJsonObject();
            JsonElement value = object.get("timestamp");
            if (value == null || value.isJsonNull() || value.getAsString().isBlank()) {
                throw new IllegalArgumentException("Webhook body is missing timestamp");
            }
            return value.getAsString();
        } catch (com.google.gson.JsonParseException | IllegalStateException | UnsupportedOperationException e) {
            throw new IllegalArgumentException("Webhook body is not valid JSON", e);
        }
    }

    static long epochMillis(String timestamp) {
        try {
            return Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Webhook timestamp is not epoch milliseconds", e);
        }
    }

    static String sha256Hex(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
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

    private static String requireNotBlank(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
