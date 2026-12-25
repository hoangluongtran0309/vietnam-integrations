package io.github.hoangluongtran0309.vietnam.zalo;

/** A request that this library sends to Zalo. */
public enum ZaloOperation {

    /** Exchanges an OAuth authorization code for the first token pair. */
    EXCHANGE_AUTHORIZATION_CODE("Zalo OAuth code exchange", false),

    /** Exchanges a refresh token for a new token pair. */
    REFRESH_TOKEN("Zalo OAuth token refresh", false),

    /** Sends a consultation text to a user of an Official Account. */
    SEND_CONSULTATION_TEXT("send OA consultation text", true),

    /** Sends a ZBS template message to a phone number. */
    SEND_ZBS_TEMPLATE("send ZBS template by phone", true);

    private final String description;
    private final boolean sendsMessage;

    ZaloOperation(String description, boolean sendsMessage) {
        this.description = description;
        this.sendsMessage = sendsMessage;
    }

    String description() {
        return description;
    }

    boolean sendsMessage() {
        return sendsMessage;
    }
}
