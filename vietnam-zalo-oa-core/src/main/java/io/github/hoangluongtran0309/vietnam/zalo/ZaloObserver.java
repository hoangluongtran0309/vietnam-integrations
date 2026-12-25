package io.github.hoangluongtran0309.vietnam.zalo;

/**
 * Receives what this library does, for metrics and traces.
 *
 * <p>The library depends on no monitoring library. The Spring Boot starter has an implementation for Micrometer
 * Observation.
 *
 * <p>The enum values passed here are safe to use as metric tags. The error of a failed request is not: its message
 * contains text from Zalo. Calls arrive on the thread that uses the library, possibly from several threads at once. An
 * exception thrown by an observer is logged and otherwise ignored, so it never makes a sent message look unsent.
 */
public interface ZaloObserver {

    /**
     * Called before a request is sent to Zalo.
     *
     * @return receives the end of this request
     */
    default RequestObservation requestStarted(ZaloOperation operation) {
        return (outcome, error) -> { };
    }

    /** Called when {@link ZaloWebhookRouter} refuses a webhook. */
    default void webhookRejected(ZaloWebhookRejectionReason reason) {
    }

    /** Returns an observer that does nothing. */
    static ZaloObserver none() {
        return new ZaloObserver() { };
    }

    /** One request to Zalo that has started. */
    @FunctionalInterface
    interface RequestObservation {

        /**
         * Called once, on the thread that started the request.
         *
         * @param error what is thrown to the caller, or {@code null} after a success
         */
        void finished(ZaloRequestOutcome outcome, Throwable error);
    }
}
