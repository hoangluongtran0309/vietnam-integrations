package io.github.hoangluongtran0309.vietnam.zalo;

/** How a request to Zalo ended, as reported to a {@link ZaloObserver}. */
public enum ZaloRequestOutcome {

    /** Zalo carried out the request. */
    SUCCESS,

    /** Zalo answered with an error. */
    REJECTED,

    /** Zalo could not be reached, so the request was not sent. */
    NOT_SENT,

    /** Zalo may have carried out the request; see {@link ZaloApiException#isOutcomeUnknown()}. */
    UNKNOWN
}
