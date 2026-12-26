package io.github.hoangluongtran0309.vietnam.zalo;

/**
 * Keeps a webhook event from being handled twice.
 *
 * <p>The same event can arrive more than once: Zalo may send it again, and a captured request can be replayed until
 * its timestamp leaves the tolerance of {@link ZaloWebhookVerifier}. This library stores nothing about handled events,
 * so the application decides how to remember them.
 *
 * <p>An implementation stores {@link ZaloWebhookEvent#idempotencyKey()} under a unique constraint, in the same
 * transaction as the changes made by the handler:
 *
 * <pre>{@code
 * public void handleOnce(ZaloWebhookEvent event, Runnable handler) {
 *     transactions.executeWithoutResult(status -> {
 *         if (insertIfAbsent(event.idempotencyKey())) {
 *             handler.run();
 *         }
 *     });
 * }
 * }</pre>
 *
 * <p>If the handler throws, the key must be rolled back with the other changes and the exception must leave this
 * method. Otherwise the event counts as handled and is lost. Calls may arrive concurrently on several threads.
 */
@FunctionalInterface
public interface ZaloWebhookDeduplicator {

    /** Runs the handler unless the event has already been handled. */
    void handleOnce(ZaloWebhookEvent event, Runnable handler);

    /** Returns the default, which runs the handler for every delivery. */
    static ZaloWebhookDeduplicator none() {
        return (event, handler) -> handler.run();
    }
}
