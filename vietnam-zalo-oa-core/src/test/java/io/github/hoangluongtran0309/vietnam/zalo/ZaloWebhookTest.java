package io.github.hoangluongtran0309.vietnam.zalo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ZaloWebhookTest {

    private static final String APP = "360846524940903967";
    private static final String SECRET = "oa-secret";
    private static final Duration TOLERANCE = ZaloWebhookVerifier.DEFAULT_TIMESTAMP_TOLERANCE;
    private final ZaloWebhookVerifier verifier = verifierAt(Instant.ofEpochMilli(1000));
    private final ZaloWebhookParser parser = new ZaloWebhookParser();

    @Test
    void verifiesAndParsesCapturedUserTextShape() {
        String body = """
                {"app_id":"360846524940903967","sender":{"id":"user-1"},
                 "recipient":{"id":"oa-1"},"event_name":"user_send_text",
                 "message":{"text":"message","msg_id":"msg-1"},"timestamp":"154390853474"}
                """.strip();
        String signature = signature(body, "154390853474");
        Instant sentAt = Instant.ofEpochMilli(154390853474L);
        ZaloWebhookVerifier verifier = verifierAt(sentAt);

        assertThat(verifier.verify(body, signature)).isTrue();
        assertThat(parser.parse(body)).isEqualTo(new UserTextMessageEvent(APP, "oa-1", "user-1", "oa-1",
                sentAt, "msg-1", "message"));
        assertThat(verifier.verify(body.replace("message", "tampered"), signature)).isFalse();
    }

    @Test
    void verifiesRawUtf8BodyWithVietnameseAndEmoji() {
        String body = event("new_event", ",\"text\":\"Xin chào Việt Nam 👋\"");
        String signature = signature(body, "1000");

        assertThat(verifier.verify(body.getBytes(StandardCharsets.UTF_8), signature)).isTrue();
        assertThat(verifier.verify(body, signature.substring(4))).isTrue();
        assertThat(verifier.verify(body, signature.toUpperCase())).isTrue();
    }

    @Test
    void rejectsChangedTimestampAndInvalidUtf8() {
        String body = event("follow", "");
        String signature = signature(body, "1000");

        assertThat(verifier.verify(body.replace("1000", "1001"), signature)).isFalse();
        assertThatThrownBy(() -> verifier.verify(new byte[] {(byte) 0xc3, (byte) 0x28}, signature))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("UTF-8");
    }

    @Test
    void rejectsCorrectlySignedRequestReplayedAfterTheTolerance() {
        Instant sentAt = Instant.parse("2026-12-25T00:00:00Z");
        String timestamp = Long.toString(sentAt.toEpochMilli());
        String body = event("follow", "").replace("1000", timestamp);
        String signature = signature(body, timestamp);

        assertThat(verifierAt(sentAt).verify(body, signature)).isTrue();
        assertThat(verifierAt(sentAt.plus(TOLERANCE)).verify(body, signature)).isTrue();
        assertThat(verifierAt(sentAt.plus(TOLERANCE).plusMillis(1)).verify(body, signature)).isFalse();
    }

    @Test
    void rejectsTimestampTooFarInTheFuture() {
        String body = event("follow", "");
        String signature = signature(body, "1000");
        Instant sentAt = Instant.ofEpochMilli(1000);

        assertThat(verifierAt(sentAt.minus(TOLERANCE)).verify(body, signature)).isTrue();
        assertThat(verifierAt(sentAt.minus(TOLERANCE).minusMillis(1)).verify(body, signature)).isFalse();
    }

    @Test
    void appliesTheToleranceToEveryOverload() {
        String body = event("follow", "");
        String signature = signature(body, "1000");
        ZaloWebhookVerifier later = verifierAt(Instant.ofEpochMilli(1000).plus(Duration.ofHours(1)));

        assertThat(later.verify(body, signature)).isFalse();
        assertThat(later.verify(body.getBytes(StandardCharsets.UTF_8), signature)).isFalse();
        assertThat(later.verify(body, "1000", signature)).isFalse();
    }

    @Test
    void usesConfiguredTolerance() {
        String body = event("follow", "");
        String signature = signature(body, "1000");
        Clock oneHourLater = Clock.fixed(Instant.ofEpochMilli(1000).plus(Duration.ofHours(1)), ZoneOffset.UTC);

        assertThat(new ZaloWebhookVerifier(APP, SECRET, oneHourLater, Duration.ofHours(1))
                .verify(body, signature)).isTrue();
        assertThat(new ZaloWebhookVerifier(APP, SECRET, oneHourLater, Duration.ofMinutes(59))
                .verify(body, signature)).isFalse();
    }

    @Test
    void defaultsToFiveMinutesOfTheSystemClock() {
        ZaloWebhookVerifier defaults = new ZaloWebhookVerifier(APP, SECRET);
        String now = Long.toString(System.currentTimeMillis());
        String sixMinutesAgo = Long.toString(System.currentTimeMillis() - Duration.ofMinutes(6).toMillis());
        String recentBody = event("follow", "").replace("1000", now);
        String oldBody = event("follow", "").replace("1000", sixMinutesAgo);

        assertThat(TOLERANCE).isEqualTo(Duration.ofMinutes(5));
        assertThat(defaults.verify(recentBody, signature(recentBody, now))).isTrue();
        assertThat(defaults.verify(oldBody, signature(oldBody, sixMinutesAgo))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PT0S", "PT-1S"})
    void rejectsZeroOrNegativeTolerance(Duration tolerance) {
        assertThatThrownBy(() -> new ZaloWebhookVerifier(APP, SECRET, Clock.systemUTC(), tolerance))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("timestampTolerance");
    }

    @Test
    void rejectsMissingClockOrTolerance() {
        assertThatThrownBy(() -> new ZaloWebhookVerifier(APP, SECRET, null, TOLERANCE))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("clock");
        assertThatThrownBy(() -> new ZaloWebhookVerifier(APP, SECRET, Clock.systemUTC(), null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("timestampTolerance");
    }

    @Test
    void rejectsSignedTimestampThatIsNotEpochMilliseconds() {
        String body = event("follow", "").replace("1000", "2026-12-25T00:00:00Z");

        assertThatThrownBy(() -> verifier.verify(body, signature(body, "2026-12-25T00:00:00Z")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("epoch milliseconds");
    }

    @Test
    void rejectsNullOrBlankVerifierCredentials() {
        assertThatThrownBy(() -> new ZaloWebhookVerifier(null, SECRET))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("appId");
        assertThatThrownBy(() -> new ZaloWebhookVerifier(" ", SECRET))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("appId");
        assertThatThrownBy(() -> new ZaloWebhookVerifier(APP, null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("oaSecretKey");
        assertThatThrownBy(() -> new ZaloWebhookVerifier(APP, " "))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("oaSecretKey");
    }

    @Test
    void parsesCoreLifecycleEventsAndKeepsUnknownRawBody() {
        assertThat(parser.parse(event("follow", ""))).isInstanceOf(FollowEvent.class);
        assertThat(parser.parse(event("unfollow", ""))).isInstanceOf(UnfollowEvent.class);
        assertThat(parser.parse(event("user_received_message",
                ",\"message\":{\"msg_id\":\"m1\",\"tracking_id\":\"t1\",\"delivery_time\":\"1001\"}")))
                .isInstanceOf(MessageDeliveredEvent.class);
        assertThat(parser.parse(event("user_seen_message",
                ",\"message\":{\"msg_id\":\"m1\",\"seen_time\":\"1002\"}")))
                .isInstanceOf(MessageSeenEvent.class);
        String unknown = event("new_event", ",\"extra\":true");
        assertThat(parser.parse(unknown)).isEqualTo(new UnknownZaloWebhookEvent(
                "new_event", APP, "oa", "user", "oa", Instant.ofEpochMilli(1000), unknown));
    }

    @Test
    void rejectsMissingSignatureAndMalformedPayload() {
        assertThat(verifier.verify(event("follow", ""), null)).isFalse();
        assertThatThrownBy(() -> verifier.verify("{}", "mac=00"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("timestamp");
        assertThatThrownBy(() -> parser.parse("not-json")).isInstanceOf(IllegalArgumentException.class);
    }

    private static ZaloWebhookVerifier verifierAt(Instant now) {
        return new ZaloWebhookVerifier(APP, SECRET, Clock.fixed(now, ZoneOffset.UTC), TOLERANCE);
    }

    private static String event(String name, String extra) {
        return "{\"app_id\":\"" + APP + "\",\"sender\":{\"id\":\"user\"},"
                + "\"recipient\":{\"id\":\"oa\"},\"event_name\":\"" + name
                + "\",\"timestamp\":\"1000\"" + extra + "}";
    }

    private static String signature(String body, String timestamp) {
        return "mac=" + ZaloWebhookVerifier.sha256Hex(APP + body + timestamp + SECRET);
    }
}
