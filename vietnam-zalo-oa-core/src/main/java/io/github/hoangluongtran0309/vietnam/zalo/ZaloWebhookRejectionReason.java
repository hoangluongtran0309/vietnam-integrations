package io.github.hoangluongtran0309.vietnam.zalo;

/** Why {@link ZaloWebhookRouter} did not accept a webhook request. */
public enum ZaloWebhookRejectionReason {

    /** The body is not a webhook: it is not UTF-8 JSON, or it has no {@code app_id} or timestamp. */
    MALFORMED_BODY,

    /** The body matches no configured Official Account, or more than one. */
    UNKNOWN_ACCOUNT,

    /** The {@code app_id} is not the application configured for the Official Account. */
    APP_ID_MISMATCH,

    /** The signature is missing or does not match the body. */
    INVALID_SIGNATURE,

    /**
     * The signature is valid, but the timestamp is too far from the current time. The request is a replay or a late
     * delivery, or the clock of this server is wrong.
     */
    TIMESTAMP_OUT_OF_TOLERANCE,

    /**
     * The webhook is authentic, but its event lacks a field that this library needs. Zalo may have changed the event.
     */
    UNREADABLE_EVENT
}
