package io.github.hoangluongtran0309.vietnam.zalo;

import java.util.function.Supplier;

/** Calls an observer without letting its failures reach the caller of this library. */
final class ZaloObserverSupport {

    private static final System.Logger LOGGER = System.getLogger(ZaloObserver.class.getName());

    private ZaloObserverSupport() {
    }

    static <T> T observe(ZaloObserver observer, ZaloOperation operation, Supplier<T> request) {
        ZaloObserver.RequestObservation observation = start(observer, operation);
        T result;
        try {
            result = request.get();
        } catch (RuntimeException | Error e) {
            finish(observation, outcome(e), e);
            throw e;
        }
        finish(observation, ZaloRequestOutcome.SUCCESS, null);
        return result;
    }

    static void webhookRejected(ZaloObserver observer, ZaloWebhookRejectionReason reason) {
        try {
            observer.webhookRejected(reason);
        } catch (RuntimeException e) {
            warn(e);
        }
    }

    private static ZaloRequestOutcome outcome(Throwable error) {
        if (!(error instanceof ZaloApiException apiError) || apiError.isOutcomeUnknown()) {
            return ZaloRequestOutcome.UNKNOWN;
        }
        return apiError.httpStatus() == 0 ? ZaloRequestOutcome.NOT_SENT : ZaloRequestOutcome.REJECTED;
    }

    private static ZaloObserver.RequestObservation start(ZaloObserver observer, ZaloOperation operation) {
        try {
            return observer.requestStarted(operation);
        } catch (RuntimeException e) {
            warn(e);
            return null;
        }
    }

    private static void finish(ZaloObserver.RequestObservation observation, ZaloRequestOutcome outcome,
                               Throwable error) {
        if (observation == null) {
            return;
        }
        try {
            observation.finished(outcome, error);
        } catch (RuntimeException e) {
            warn(e);
        }
    }

    private static void warn(RuntimeException error) {
        LOGGER.log(System.Logger.Level.WARNING, "A Zalo observer failed; the observed call is not affected", error);
    }
}
