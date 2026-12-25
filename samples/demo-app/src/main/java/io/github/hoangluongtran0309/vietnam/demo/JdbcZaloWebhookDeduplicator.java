package io.github.hoangluongtran0309.vietnam.demo;

import io.github.hoangluongtran0309.vietnam.zalo.ZaloWebhookDeduplicator;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloWebhookEvent;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

/** Handles each webhook once by storing its key in the same PostgreSQL transaction as the changes of the listeners. */
final class JdbcZaloWebhookDeduplicator implements ZaloWebhookDeduplicator {

    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;

    JdbcZaloWebhookDeduplicator(DataSource dataSource) {
        this.jdbc = JdbcClient.create(dataSource);
        this.transactions = new TransactionTemplate(new JdbcTransactionManager(dataSource));
        jdbc.sql("""
                CREATE TABLE IF NOT EXISTS processed_zalo_webhook (
                    idempotency_key VARCHAR(255) PRIMARY KEY,
                    processed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
                )
                """).update();
    }

    @Override
    public void handleOnce(ZaloWebhookEvent event, Runnable handler) {
        transactions.executeWithoutResult(status -> {
            // A second delivery waits here until the first one commits or rolls back.
            int inserted = jdbc.sql("""
                            INSERT INTO processed_zalo_webhook (idempotency_key) VALUES (:key)
                            ON CONFLICT DO NOTHING
                            """)
                    .param("key", event.idempotencyKey())
                    .update();
            if (inserted == 1) {
                handler.run();
            }
        });
    }
}
