package io.github.hoangluongtran0309.vietnam.zalo.autoconfigure;

import io.github.hoangluongtran0309.vietnam.zalo.ZaloApiException;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloObserver;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloOperation;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloReauthorizationRequiredException;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloWebhookRejectionReason;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

import java.util.Locale;
import java.util.Objects;

/** Reports requests to Zalo and refused webhooks as Micrometer observations. */
final class MicrometerZaloObserver implements ZaloObserver {

    static final String REQUESTS = "zalo.client.requests";
    static final String WEBHOOK_REJECTIONS = "zalo.webhook.rejections";

    private final ObservationRegistry registry;

    MicrometerZaloObserver(ObservationRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    @Override
    public RequestObservation requestStarted(ZaloOperation operation) {
        Observation observation = Observation.createNotStarted(REQUESTS, registry)
                .contextualName("zalo " + tag(operation))
                .lowCardinalityKeyValue("operation", tag(operation))
                .start();
        Observation.Scope scope = observation.openScope();
        return (outcome, error) -> {
            scope.close();
            observation.lowCardinalityKeyValue("outcome", tag(outcome));
            if (error != null) {
                observation.error(withoutTextFromZalo(error));
            }
            observation.stop();
        };
    }

    @Override
    public void webhookRejected(ZaloWebhookRejectionReason reason) {
        Observation.createNotStarted(WEBHOOK_REJECTIONS, registry)
                .contextualName("zalo webhook rejected")
                .lowCardinalityKeyValue("reason", tag(reason))
                .start()
                .stop();
    }

    /**
     * Tracers export the message of an error. After an HTTP response this message contains text from Zalo, which could
     * include the phone number or the user ID. A {@link ZaloReauthorizationRequiredException} concerns no recipient.
     */
    private static Throwable withoutTextFromZalo(Throwable error) {
        if (error instanceof ZaloApiException apiError && apiError.httpStatus() != 0
                && !(error instanceof ZaloReauthorizationRequiredException)) {
            return new ZaloApiException(apiError.operation(), apiError.httpStatus(), apiError.apiErrorCode(),
                    "the exception thrown to the caller has the details");
        }
        return error;
    }

    private static String tag(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }
}
