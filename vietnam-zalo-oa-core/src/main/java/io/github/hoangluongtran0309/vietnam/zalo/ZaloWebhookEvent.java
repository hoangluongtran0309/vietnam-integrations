package io.github.hoangluongtran0309.vietnam.zalo;

import java.time.Instant;

/** Framework-neutral webhook event. Spring publishes these records directly as application events. */
public sealed interface ZaloWebhookEvent permits UserTextMessageEvent, FollowEvent, UnfollowEvent,
        MessageDeliveredEvent, MessageSeenEvent, UnknownZaloWebhookEvent {

    String eventName();
    String appId();
    String oaId();
    String senderId();
    String recipientId();
    Instant occurredAt();

    /**
     * Returns a key for recognizing an event that is delivered more than once: {@code oaId:eventName:messageId}.
     *
     * <p>Events without a message id use {@code oaId:eventName:timestamp:senderId}. For an event this library does not
     * model, the message id may be that of another message, so the last part is a SHA-256 digest of the raw body.
     *
     * <p>The key can contain a Zalo user id. Do not use it as a metric tag.
     */
    default String idempotencyKey() {
        return oaId() + ":" + eventName() + ":" + occurredAt().toEpochMilli() + ":" + senderId();
    }
}
