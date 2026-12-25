package io.github.hoangluongtran0309.vietnam.zalo;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ZaloObserverTest {

    private static final Instant NOW = Instant.ofEpochMilli(1000);
    private static final String MESSAGE_SENT = "{\"error\":0,\"data\":"
            + "{\"message_id\":\"m\",\"msg_id\":\"m\",\"sent_time\":\"1000\"}}";
    private static final String NEW_TOKEN = "{\"access_token\":\"new-access\",\"refresh_token\":\"new-refresh\","
            + "\"expires_in\":\"90000\"}";

    private final RecordingObserver observer = new RecordingObserver();
    private final InMemoryZaloTokenStore tokenStore = new InMemoryZaloTokenStore();
    private WireMockServer server;

    @BeforeEach
    void startServer() {
        server = new WireMockServer(0);
        server.start();
        tokenStore.save("oa", new ZaloToken("access", "refresh", NOW.plus(Duration.ofHours(1))));
    }

    @AfterEach
    void stopServer() {
        server.stop();
    }

    @Test
    void reportsEveryKindOfRequest() {
        server.stubFor(post("/oauth").willReturn(okJson(NEW_TOKEN)));
        server.stubFor(post("/message").willReturn(okJson(MESSAGE_SENT)));
        server.stubFor(post("/zbs").willReturn(okJson(MESSAGE_SENT)));
        ZaloOaRegistry registry = registry(observer);

        registry.oauthClient("default").exchangeAuthorizationCode("code", "verifier");
        sendText(registry);
        registry.oa("default").zbs().sendTemplateByPhone(
                new ZbsPhoneTemplateRequest("84912345678", "template", Map.of(), "tracking"));

        assertThat(observer.events).containsExactly(
                "EXCHANGE_AUTHORIZATION_CODE started", "EXCHANGE_AUTHORIZATION_CODE SUCCESS null",
                "SEND_CONSULTATION_TEXT started", "SEND_CONSULTATION_TEXT SUCCESS null",
                "SEND_ZBS_TEMPLATE started", "SEND_ZBS_TEMPLATE SUCCESS null");
    }

    @Test
    void reportsTheTokenRefreshBeforeTheMessageThatNeededIt() {
        server.stubFor(post("/oauth").willReturn(okJson(NEW_TOKEN)));
        server.stubFor(post("/message").willReturn(okJson(MESSAGE_SENT)));
        tokenStore.save("oa", new ZaloToken("access", "refresh", NOW));

        sendText(registry(observer));

        assertThat(observer.events).containsExactly(
                "REFRESH_TOKEN started", "REFRESH_TOKEN SUCCESS null",
                "SEND_CONSULTATION_TEXT started", "SEND_CONSULTATION_TEXT SUCCESS null");
    }

    @Test
    void reportsHowAFailedMessageEnded() {
        ZaloOaRegistry registry = registry(observer);
        server.stubFor(post("/message").willReturn(okJson("{\"error\":-201,\"message\":\"rejected\"}")));
        assertThatThrownBy(() -> sendText(registry)).isInstanceOf(ZaloApiException.class);
        server.stubFor(post("/message").willReturn(aResponse().withStatus(503)));
        assertThatThrownBy(() -> sendText(registry)).isInstanceOf(ZaloApiException.class);
        server.stubFor(post("/message").willReturn(okJson("{\"error\":0}")));
        assertThatThrownBy(() -> sendText(registry)).isInstanceOf(ZaloApiException.class);
        server.stop();
        assertThatThrownBy(() -> sendText(registry)).isInstanceOf(ZaloApiException.class);

        assertThat(observer.events).filteredOn(event -> !event.endsWith("started")).containsExactly(
                "SEND_CONSULTATION_TEXT REJECTED ZaloApiException",
                "SEND_CONSULTATION_TEXT UNKNOWN ZaloApiException",
                "SEND_CONSULTATION_TEXT UNKNOWN ZaloApiException",
                "SEND_CONSULTATION_TEXT NOT_SENT ZaloApiException");
    }

    @Test
    void reportsThatAnOperatorMustAuthorizeAgain() {
        server.stubFor(post("/oauth").willReturn(okJson("{\"error\":-14014,\"message\":\"expired\"}")));
        tokenStore.save("oa", new ZaloToken("access", "refresh", NOW));

        assertThatThrownBy(() -> sendText(registry(observer)))
                .isInstanceOf(ZaloReauthorizationRequiredException.class);

        assertThat(observer.events).containsExactly(
                "REFRESH_TOKEN started", "REFRESH_TOKEN REJECTED ZaloReauthorizationRequiredException");
    }

    @Test
    void neverChangesTheResultOfAMessageWhenTheObserverFails() {
        server.stubFor(post("/message").willReturn(okJson(MESSAGE_SENT)));

        ZaloObserver failsAtStart = new ZaloObserver() {
            @Override public RequestObservation requestStarted(ZaloOperation operation) {
                throw new IllegalStateException("observer failed");
            }
        };
        ZaloObserver failsAtEnd = new ZaloObserver() {
            @Override public RequestObservation requestStarted(ZaloOperation operation) {
                return (outcome, error) -> {
                    throw new IllegalStateException("observer failed");
                };
            }
        };

        assertThat(sendText(registry(failsAtStart)).messageId()).isEqualTo("m");
        assertThat(sendText(registry(failsAtEnd)).messageId()).isEqualTo("m");
        server.verify(2, postRequestedFor(urlEqualTo("/message")));
    }

    @Test
    void reportsWhyAWebhookWasRefused() {
        ZaloWebhookRouter router = new ZaloWebhookRouter(registry(observer));
        ZaloWebhookRouter muchLater = new ZaloWebhookRouter(ZaloOaRegistry.builder(accounts(), tokenStore)
                .clock(Clock.fixed(NOW.plus(Duration.ofDays(1)), ZoneOffset.UTC)).observer(observer).build());
        String follow = "{\"app_id\":\"app\",\"oa_id\":\"oa\",\"sender\":{\"id\":\"user\"},"
                + "\"event_name\":\"follow\",\"timestamp\":\"1000\"}";
        String textWithoutMessage = follow.replace("follow", "user_send_text");
        String otherAccount = follow.replace("\"oa\"", "\"other\"");
        String otherApplication = follow.replace("\"app\"", "\"other\"");

        assertThat(route(router, follow, signature(follow))).isInstanceOf(FollowEvent.class);
        assertThat(observer.events).isEmpty();

        assertThatThrownBy(() -> route(router, "not-json", "mac=bad"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> route(router, otherAccount, signature(otherAccount)))
                .isInstanceOf(ZaloWebhookRejectedException.class);
        assertThatThrownBy(() -> route(router, otherApplication, signature(otherApplication)))
                .isInstanceOf(ZaloWebhookRejectedException.class);
        assertThatThrownBy(() -> route(router, follow, "mac=bad"))
                .isInstanceOf(ZaloWebhookRejectedException.class);
        assertThatThrownBy(() -> route(muchLater, follow, signature(follow)))
                .isInstanceOf(ZaloWebhookRejectedException.class);
        assertThatThrownBy(() -> route(router, textWithoutMessage, signature(textWithoutMessage)))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(observer.events).containsExactly("MALFORMED_BODY", "UNKNOWN_ACCOUNT", "APP_ID_MISMATCH",
                "INVALID_SIGNATURE", "TIMESTAMP_OUT_OF_TOLERANCE", "UNREADABLE_EVENT");
    }

    @Test
    void stillRefusesTheWebhookWhenTheObserverFails() {
        ZaloWebhookRouter router = new ZaloWebhookRouter(registry(new ZaloObserver() {
            @Override public void webhookRejected(ZaloWebhookRejectionReason reason) {
                throw new IllegalStateException("observer failed");
            }
        }));
        String body = "{\"app_id\":\"app\",\"oa_id\":\"oa\",\"event_name\":\"follow\",\"timestamp\":\"1000\"}";

        assertThatThrownBy(() -> route(router, body, "mac=bad")).isInstanceOf(ZaloWebhookRejectedException.class);
    }

    private static ZaloMessageResult sendText(ZaloOaRegistry registry) {
        return registry.oa("default").messaging()
                .sendConsultationText(new ZaloConsultationTextRequest("user", "Xin chào"));
    }

    private static ZaloWebhookEvent route(ZaloWebhookRouter router, String body, String signature) {
        return router.route(body.getBytes(StandardCharsets.UTF_8), signature);
    }

    private static String signature(String body) {
        return "mac=" + ZaloWebhookVerifier.sha256Hex("app" + body + "1000" + "oa-secret");
    }

    private ZaloOaRegistry registry(ZaloObserver observer) {
        return ZaloOaRegistry.builder(accounts(), tokenStore)
                .oauthEndpoint(URI.create(server.baseUrl() + "/oauth"))
                .messagingEndpoint(URI.create(server.baseUrl() + "/message"))
                .zbsEndpoint(URI.create(server.baseUrl() + "/zbs"))
                .clock(Clock.fixed(NOW, ZoneOffset.UTC))
                .observer(observer)
                .build();
    }

    private static List<ZaloAccountConfig> accounts() {
        return List.of(new ZaloAccountConfig("default", "app", "app-secret", "oa", "oa-secret"));
    }

    private static final class RecordingObserver implements ZaloObserver {

        private final List<String> events = new ArrayList<>();

        @Override
        public RequestObservation requestStarted(ZaloOperation operation) {
            events.add(operation + " started");
            return (outcome, error) -> events.add(operation + " " + outcome + " "
                    + (error == null ? null : error.getClass().getSimpleName()));
        }

        @Override
        public void webhookRejected(ZaloWebhookRejectionReason reason) {
            events.add(reason.name());
        }
    }
}
