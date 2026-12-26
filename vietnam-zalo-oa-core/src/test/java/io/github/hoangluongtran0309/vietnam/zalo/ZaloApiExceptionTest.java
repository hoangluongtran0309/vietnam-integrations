package io.github.hoangluongtran0309.vietnam.zalo;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.stream.Stream;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class ZaloApiExceptionTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-25T00:00:00Z"), ZoneOffset.UTC);

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private Duration requestTimeout = Duration.ofSeconds(10);
    private WireMockServer server;

    @BeforeEach
    void startServer() {
        server = new WireMockServer(0);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop();
    }

    static Stream<Arguments> messageFailures() {
        boolean retryable = true;
        boolean outcomeUnknown = true;
        return Stream.of(
                arguments("API error", okJson("{\"error\":-201,\"message\":\"rejected\"}"), false, false),
                arguments("API limit", okJson("{\"error\":-32,\"message\":\"limit\"}"), retryable, false),
                arguments("HTTP 429", aResponse().withStatus(429), retryable, false),
                arguments("HTTP 400", aResponse().withStatus(400), false, false),
                arguments("HTTP 502 from a gateway", aResponse().withStatus(502).withBody("<html>"),
                        false, outcomeUnknown),
                arguments("HTTP 503 with an API error", okJson("{\"error\":-1}").withStatus(503),
                        false, outcomeUnknown),
                arguments("success that is not JSON", aResponse().withBody("OK"), false, outcomeUnknown),
                arguments("success without data", okJson("{\"error\":0}"), false, outcomeUnknown),
                arguments("success with an unexpected message id",
                        okJson("{\"error\":0,\"data\":{\"message_id\":{},\"msg_id\":{},\"sent_time\":\"1\"}}"),
                        false, outcomeUnknown),
                arguments("connection closed", aResponse().withFault(Fault.EMPTY_RESPONSE), false, outcomeUnknown),
                arguments("connection reset", aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER),
                        false, outcomeUnknown));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("messageFailures")
    void classifiesFailuresOfConsultationTexts(String name, ResponseDefinitionBuilder response,
                                               boolean retryable, boolean outcomeUnknown) {
        server.stubFor(post("/message").willReturn(response));

        ZaloApiException failure = consultationTextFailure(validToken());

        assertThat(failure.operation()).isEqualTo("send OA consultation text");
        assertThat(failure.isRetryable()).isEqualTo(retryable);
        assertThat(failure.isOutcomeUnknown()).isEqualTo(outcomeUnknown);
        server.verify(1, postRequestedFor(urlEqualTo("/message")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("messageFailures")
    void classifiesFailuresOfZbsTemplates(String name, ResponseDefinitionBuilder response,
                                          boolean retryable, boolean outcomeUnknown) {
        server.stubFor(post("/message").willReturn(response));

        ZaloApiException failure = zbsTemplateFailure();

        assertThat(failure.operation()).isEqualTo("send ZBS template by phone");
        assertThat(failure.isRetryable()).isEqualTo(retryable);
        assertThat(failure.isOutcomeUnknown()).isEqualTo(outcomeUnknown);
        server.verify(1, postRequestedFor(urlEqualTo("/message")));
    }

    static Stream<Arguments> refreshFailures() {
        boolean retryable = true;
        boolean outcomeUnknown = true;
        return Stream.of(
                arguments("reauthorization required", okJson("{\"error\":-14014}"), false, false),
                arguments("other API error", okJson("{\"error\":-1}"), false, false),
                arguments("HTTP 429", aResponse().withStatus(429), retryable, false),
                arguments("HTTP 503", aResponse().withStatus(503), retryable, outcomeUnknown),
                arguments("success without a token", okJson("{}"), retryable, outcomeUnknown));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refreshFailures")
    void allowsAnotherCallWhenOnlyTheTokenRefreshFailed(String name, ResponseDefinitionBuilder response,
                                                        boolean retryable, boolean outcomeUnknown) {
        server.stubFor(post("/oauth").willReturn(response));

        ZaloApiException failure = consultationTextFailure(expiredToken());

        assertThat(failure.operation()).isEqualTo("Zalo OAuth token refresh");
        assertThat(failure.isRetryable()).isEqualTo(retryable);
        assertThat(failure.isOutcomeUnknown()).isEqualTo(outcomeUnknown);
        server.verify(1, postRequestedFor(urlEqualTo("/oauth")));
        server.verify(0, postRequestedFor(urlEqualTo("/message")));
    }

    @Test
    void doesNotKnowTheOutcomeAfterATimeout() {
        server.stubFor(post(anyUrl()).willReturn(okJson("{}")));
        // Opens the connection first, because a timeout while connecting means that nothing was sent.
        consultationTextFailure(validToken());

        server.stubFor(post(anyUrl()).willReturn(okJson("{}").withFixedDelay(1_000)));
        requestTimeout = Duration.ofMillis(300);

        assertThat(consultationTextFailure(validToken())).hasCauseInstanceOf(HttpTimeoutException.class)
                .returns(true, ZaloApiException::isOutcomeUnknown)
                .returns(false, ZaloApiException::isRetryable);
        assertThat(zbsTemplateFailure()).hasCauseInstanceOf(HttpTimeoutException.class)
                .returns(true, ZaloApiException::isOutcomeUnknown)
                .returns(false, ZaloApiException::isRetryable);
        assertThat(consultationTextFailure(expiredToken())).hasCauseInstanceOf(HttpTimeoutException.class)
                .returns("Zalo OAuth token refresh", ZaloApiException::operation)
                .returns(true, ZaloApiException::isOutcomeUnknown)
                .returns(true, ZaloApiException::isRetryable);
    }

    @Test
    void knowsThatNothingWasSentWhenTheConnectionIsRefused() {
        HttpZaloOaClient client = new HttpZaloOaClient(tokenManager(validToken()), httpClient, uri("/message"),
                requestTimeout);
        server.stop();

        ZaloApiException failure = consultationTextFailure(client);

        assertThat(failure).hasMessageContaining("was not sent");
        assertThat(failure.isRetryable()).isTrue();
        assertThat(failure.isOutcomeUnknown()).isFalse();
    }

    @Test
    void tellsAConnectTimeoutFromARequestTimeout() {
        ZaloApiException connectTimeout = failureCausedBy(new HttpConnectTimeoutException("connect timed out"));
        ZaloApiException requestTimeout = failureCausedBy(new HttpTimeoutException("request timed out"));

        assertThat(connectTimeout.isRetryable()).isTrue();
        assertThat(connectTimeout.isOutcomeUnknown()).isFalse();
        assertThat(requestTimeout.isRetryable()).isFalse();
        assertThat(requestTimeout.isOutcomeUnknown()).isTrue();
    }

    @Test
    void treatsExceptionsCreatedByApplicationsAsMessageFailures() {
        assertThat(new ZaloApiException("custom", "I/O error", new IOException()))
                .returns(true, ZaloApiException::isOutcomeUnknown)
                .returns(false, ZaloApiException::isRetryable);
        assertThat(new ZaloApiException("custom", 400, -201, "rejected"))
                .returns(false, ZaloApiException::isOutcomeUnknown)
                .returns(false, ZaloApiException::isRetryable);
    }

    private static ZaloApiException failureCausedBy(IOException cause) {
        return new ZaloApiException(ZaloOperation.SEND_CONSULTATION_TEXT, "failed", cause);
    }

    private ZaloApiException consultationTextFailure(ZaloToken token) {
        return consultationTextFailure(new HttpZaloOaClient(tokenManager(token), httpClient, uri("/message"),
                requestTimeout));
    }

    private static ZaloApiException consultationTextFailure(HttpZaloOaClient client) {
        return catchThrowableOfType(ZaloApiException.class,
                () -> client.sendConsultationText(new ZaloConsultationTextRequest("user", "Xin chào")));
    }

    private ZaloApiException zbsTemplateFailure() {
        HttpZaloZbsClient client = new HttpZaloZbsClient(tokenManager(validToken()), httpClient, uri("/message"),
                requestTimeout);
        return catchThrowableOfType(ZaloApiException.class, () -> client.sendTemplateByPhone(
                new ZbsPhoneTemplateRequest("84912345678", "template", Map.of(), "tracking")));
    }

    private ZaloTokenManager tokenManager(ZaloToken token) {
        InMemoryZaloTokenStore store = new InMemoryZaloTokenStore();
        store.save("oa", token);
        return new ZaloTokenManager("oa", store, new HttpZaloOAuthClient("app", "secret", httpClient,
                uri("/oauth"), requestTimeout, CLOCK), CLOCK);
    }

    private static ZaloToken validToken() {
        return new ZaloToken("access", "refresh", CLOCK.instant().plus(Duration.ofHours(1)));
    }

    private static ZaloToken expiredToken() {
        return new ZaloToken("access", "refresh", CLOCK.instant());
    }

    private URI uri(String path) {
        return URI.create(server.baseUrl() + path);
    }
}
