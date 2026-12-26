package io.github.hoangluongtran0309.vietnam.zalo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class ZaloWebhookDeduplicatorTest {

    private final ZaloWebhookParser parser = new ZaloWebhookParser();

    @ParameterizedTest
    @CsvSource({
            "user-text.json, oa-2:user_send_text:msg-1",
            "delivered.json, oa-2:user_received_message:msg-2",
            "seen.json, oa-2:user_seen_message:msg-2",
            "follow.json, oa-2:follow:1000:user-2",
            "unfollow.json, oa-2:unfollow:1000:user-2"
    })
    void identifiesEventsByOfficialAccountEventNameAndMessage(String fixture, String expectedKey) {
        assertThat(parser.parse(fixture(fixture), "oa-2").idempotencyKey()).isEqualTo(expectedKey);
    }

    @Test
    void keepsEventsOfDifferentOfficialAccountsApart() {
        String body = fixture("user-text.json");

        assertThat(parser.parse(body, "oa-1").idempotencyKey())
                .isNotEqualTo(parser.parse(body, "oa-2").idempotencyKey());
    }

    @Test
    void identifiesUnknownEventsByTheirWholeBody() {
        // Both reactions refer to the same message, so its id cannot identify them.
        String heart = reaction("/-heart");
        String like = reaction("/-strong");

        assertThat(parser.parse(heart, "oa-2").idempotencyKey())
                .isEqualTo(parser.parse(heart, "oa-2").idempotencyKey())
                .isNotEqualTo(parser.parse(like, "oa-2").idempotencyKey())
                .isEqualTo("oa-2:user_reacted_message:" + ZaloWebhookVerifier.sha256Hex(heart));
    }

    @Test
    void handlesEveryDeliveryByDefault() {
        ZaloWebhookEvent event = parser.parse(fixture("user-text.json"));
        AtomicInteger handled = new AtomicInteger();

        ZaloWebhookDeduplicator.none().handleOnce(event, handled::incrementAndGet);
        ZaloWebhookDeduplicator.none().handleOnce(event, handled::incrementAndGet);

        assertThat(handled).hasValue(2);
    }

    private static String reaction(String icon) {
        return "{\"app_id\":\"app\",\"sender\":{\"id\":\"user-2\"},\"recipient\":{\"id\":\"oa-2\"},"
                + "\"event_name\":\"user_reacted_message\",\"message\":{\"msg_id\":\"msg-1\",\"react_icon\":\""
                + icon + "\"},\"timestamp\":\"1000\"}";
    }

    private static String fixture(String name) {
        String path = "/zalo/webhook/" + name;
        try (var input = Objects.requireNonNull(
                ZaloWebhookDeduplicatorTest.class.getResourceAsStream(path), path)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
