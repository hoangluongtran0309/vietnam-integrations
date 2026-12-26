package io.github.hoangluongtran0309.vietnam.demo;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.jayway.jsonpath.JsonPath;
import io.github.hoangluongtran0309.vietnam.demo.ZaloContractEndToEndTest.MutableClock;
import io.github.hoangluongtran0309.vietnam.zalo.UserTextMessageEvent;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloConsultationTextRequest;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloOaClient;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloToken;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloTokenStore;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "vietnam.zalo-oa.enabled=true",
        "vietnam.zalo-oa.app-id=app",
        "vietnam.zalo-oa.secret-key=test-app-secret",
        "vietnam.zalo-oa.oa-id=oa-2",
        "vietnam.zalo-oa.oa-secret-key=test-oa-secret",
        "vietnam.zalo-oa.token-store=jdbc",
        "vietnam.zalo-oa.webhook.enabled=true"
})
@Import(ZaloWebhookEndToEndTest.FakeZaloConfiguration.class)
class ZaloWebhookEndToEndTest {

    private static final String TOKEN_PATH = "/v4/oa/access_token";
    private static final String MESSAGE_PATH = "/v3.0/oa/message/cs";
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final WireMockServer ZALO = new WireMockServer(options().dynamicPort());
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withInitScript("io/github/hoangluongtran0309/vietnam/zalo/postgresql/V1__create_zalo_oa_tokens.sql");

    static {
        ZALO.start();
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("demo.zalo.jdbc-url", POSTGRES::getJdbcUrl);
        properties.add("demo.zalo.jdbc-user", POSTGRES::getUsername);
        properties.add("demo.zalo.jdbc-password", POSTGRES::getPassword);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private MutableClock clock;

    @Autowired
    private ZaloTokenStore tokenStore;

    @Autowired
    private MeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        ZALO.resetAll();
        ZALO.stubFor(post(MESSAGE_PATH).willReturn(okJson(fixture("zalo/http/oa-message-success.json"))));
        ZALO.stubFor(post(TOKEN_PATH).willReturn(okJson(fixture("zalo/http/oauth-refreshed-token.json"))));
        tokenStore.save("oa-2", new ZaloToken("access", "refresh", clock.instant().plus(Duration.ofHours(1))));
        meterRegistry.clear();
    }

    @AfterAll
    static void stopFakeServices() {
        ZALO.stop();
        POSTGRES.stop();
    }

    @Test
    void handlesAWebhookOnceWhenItArrivesAgain() {
        String webhook = webhook("arrives-twice");

        assertThat(deliver(webhook)).isEqualTo(200);
        assertThat(deliver(webhook)).isEqualTo(200);
        assertThat(deliver(webhook("another-message"))).isEqualTo(200);

        assertThatRepliesSent(2);
    }

    @Test
    void handlesAWebhookOnceWhenItArrivesInParallel() {
        ZALO.stubFor(post(MESSAGE_PATH).willReturn(
                okJson(fixture("zalo/http/oa-message-success.json")).withFixedDelay(300)));
        HttpRequest delivery = delivery(webhook("arrives-in-parallel"));

        List<CompletableFuture<HttpResponse<String>>> responses =
                Stream.generate(() -> send(delivery)).limit(4).toList();

        assertThat(responses).extracting(response -> response.join().statusCode()).containsOnly(200);
        assertThatRepliesSent(1);
    }

    @Test
    void handlesAWebhookAgainWhenTheFirstAttemptFailed() {
        ZALO.stubFor(post(MESSAGE_PATH).willReturn(okJson("{\"error\":-32,\"message\":\"limit reached\"}")));
        String webhook = webhook("fails-once");
        assertThat(deliver(webhook)).isEqualTo(500);

        ZALO.stubFor(post(MESSAGE_PATH).willReturn(okJson(fixture("zalo/http/oa-message-success.json"))));
        assertThat(deliver(webhook)).isEqualTo(200);
        assertThat(deliver(webhook)).isEqualTo(200);

        assertThatRepliesSent(2);
        assertThat(count("zalo.client.requests", "operation:send_consultation_text", "outcome:rejected")).isOne();
        assertThat(count("zalo.client.requests", "operation:send_consultation_text", "outcome:success")).isOne();
    }

    @Test
    void refusesAReplayedWebhookOnceTheToleranceHasPassed() {
        String handled = webhook("handled");
        String intercepted = webhook("intercepted");
        assertThat(deliver(handled)).isEqualTo(200);

        clock.advance(Duration.ofMinutes(5).plusMillis(1));

        assertThat(deliver(handled)).isEqualTo(401);
        assertThat(deliver(intercepted)).isEqualTo(401);
        assertThatRepliesSent(1);
        assertThat(count("zalo.webhook.rejections", "reason:timestamp_out_of_tolerance")).isEqualTo(2);
    }

    @Test
    void showsRequestsAndTokenRefreshesInActuator() {
        clock.advance(Duration.ofHours(2));

        assertThat(deliver(webhook("needs-a-new-token"))).isEqualTo(200);

        assertThat(count("zalo.client.requests", "operation:refresh_token", "outcome:success")).isOne();
        assertThat(count("zalo.client.requests", "operation:send_consultation_text", "outcome:success")).isOne();
        assertThat(metric("zalo.client.requests").body()).doesNotContain("user-2");
    }

    private static void assertThatRepliesSent(int count) {
        ZALO.verify(count, postRequestedFor(urlEqualTo(MESSAGE_PATH)));
    }

    private int deliver(String webhook) {
        return send(delivery(webhook)).join().statusCode();
    }

    private HttpRequest delivery(String webhook) {
        return HttpRequest.newBuilder(appUri("/webhooks/zalo"))
                .header("Content-Type", "application/json")
                .header("X-ZEvent-Signature", signature(webhook))
                .POST(HttpRequest.BodyPublishers.ofString(webhook))
                .build();
    }

    private int count(String metric, String... tags) {
        HttpResponse<String> response = metric(metric, tags);
        assertThat(response.statusCode()).isEqualTo(200);
        List<Double> counts = JsonPath.read(response.body(), "$.measurements[?(@.statistic == 'COUNT')].value");
        return counts.get(0).intValue();
    }

    private HttpResponse<String> metric(String metric, String... tags) {
        String query = Stream.of(tags).map(tag -> "tag=" + tag).collect(Collectors.joining("&"));
        return send(HttpRequest.newBuilder(appUri("/actuator/metrics/" + metric + "?" + query)).build()).join();
    }

    private URI appUri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static CompletableFuture<HttpResponse<String>> send(HttpRequest request) {
        return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString());
    }

    private String webhook(String messageId) {
        return fixture("zalo/webhook/user-text.json")
                .replace("\"msg-1\"", "\"" + messageId + "\"")
                .replace("\"1000\"", "\"" + clock.millis() + "\"");
    }

    private static String signature(String webhook) {
        String input = "app" + webhook + JsonPath.<String>read(webhook, "$.timestamp") + "test-oa-secret";
        try {
            return "mac=" + HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String fixture(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeZaloConfiguration {

        @Bean
        MutableClock testClock() {
            return new MutableClock(Instant.parse("2026-11-17T00:00:00Z"));
        }

        /** Sends the requests of the starter to the fake server, so its own clients and endpoints are tested. */
        @Bean
        HttpClient zaloHttpClient() throws Exception {
            HttpClient client = mock(HttpClient.class);
            when(client.send(any(), any())).thenAnswer(call -> {
                HttpRequest request = call.getArgument(0);
                HttpResponse.BodyHandler<?> bodyHandler = call.getArgument(1);
                URI fakeUri = URI.create(ZALO.baseUrl() + request.uri().getPath());
                return HTTP.send(HttpRequest.newBuilder(request, (name, value) -> true).uri(fakeUri).build(),
                        bodyHandler);
            });
            return client;
        }

        @Bean
        AutoReply autoReply(ZaloOaClient messaging) {
            return new AutoReply(messaging);
        }
    }

    /** Answers every message, so the fake server receives one request each time a webhook is handled. */
    static final class AutoReply {

        private final ZaloOaClient messaging;

        AutoReply(ZaloOaClient messaging) {
            this.messaging = messaging;
        }

        @EventListener
        void reply(UserTextMessageEvent event) {
            messaging.sendConsultationText(new ZaloConsultationTextRequest(event.senderId(), "Cảm ơn bạn đã nhắn tin"));
        }
    }
}
