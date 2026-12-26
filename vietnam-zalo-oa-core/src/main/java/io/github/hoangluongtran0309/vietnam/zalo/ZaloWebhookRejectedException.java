package io.github.hoangluongtran0309.vietnam.zalo;

import java.util.Objects;

/** Indicates that a webhook could not be authenticated for a configured Official Account. */
public final class ZaloWebhookRejectedException extends ZaloException {

    private final ZaloWebhookRejectionReason reason;

    public ZaloWebhookRejectedException(String message) {
        super(message);
        this.reason = null;
    }

    public ZaloWebhookRejectedException(ZaloWebhookRejectionReason reason, String message) {
        super(message);
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    /** Returns why the webhook was rejected, or {@code null} if the exception was created without a reason. */
    public ZaloWebhookRejectionReason reason() {
        return reason;
    }
}
