package io.github.hoangluongtran0309.vietnam.zalo;

/** A request that this library sends to Zalo. */
enum ZaloOperation {

    EXCHANGE_AUTHORIZATION_CODE("Zalo OAuth code exchange", false),
    REFRESH_TOKEN("Zalo OAuth token refresh", false),
    SEND_CONSULTATION_TEXT("send OA consultation text", true),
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
