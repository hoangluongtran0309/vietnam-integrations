package io.github.hoangluongtran0309.vietnam.zalo.autoconfigure;

import io.github.hoangluongtran0309.vietnam.zalo.InMemoryZaloTokenStore;
import io.github.hoangluongtran0309.vietnam.zalo.UnknownZaloWebhookEvent;
import io.github.hoangluongtran0309.vietnam.zalo.UserTextMessageEvent;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloAccountConfig;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloException;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloOaRegistry;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloWebhookDeduplicator;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloWebhookEvent;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloWebhookRejectedException;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloWebhookRejectionReason;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloWebhookRouter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.context.servlet.AnnotationConfigServletWebApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ZaloWebhookAutoConfigurationTest {

    private static final String WEBHOOK_PATH = "/webhooks/zalo";
    private static final Instant SENT_AT = Instant.ofEpochMilli(1000);

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner(
            WebApplicationContextRunner.withMockServletContext(AnnotationConfigServletWebApplicationContext::new))
            .withConfiguration(AutoConfigurations.of(ZaloOaAutoConfiguration.class, ZaloWebhookAutoConfiguration.class))
            .withPropertyValues("vietnam.zalo-oa.app-id=app", "vietnam.zalo-oa.secret-key=app-secret",
                    "vietnam.zalo-oa.oa-id=oa");

    @Test
    void webhookIsOptIn() {
        runner.run(ctx -> {
            assertThat(ctx).doesNotHaveBean(ZaloWebhookRouter.class);
            assertThat(ctx).doesNotHaveBean(ZaloWebhookDeduplicator.class);
            assertThat(ctx).doesNotHaveBean(ZaloWebhookController.class);
        });
    }

    @Test
    void registersRouterAndControllerInServletApplicationWhenEnabled() {
        runner.withPropertyValues("vietnam.zalo-oa.webhook.enabled=true",
                        "vietnam.zalo-oa.oa-secret-key=oa-secret")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(ZaloWebhookRouter.class);
                    assertThat(ctx).hasSingleBean(ZaloWebhookController.class);
                });
    }

    @Test
    void failsFastWhenLegacyWebhookSecretIsMissing() {
        runner.withPropertyValues("vietnam.zalo-oa.webhook.enabled=true")
                .run(ctx -> assertThat(ctx).hasFailed().getFailure().rootCause()
                        .hasMessageContaining("vietnam.zalo-oa.oa-secret-key")
                        .hasMessageNotContaining("app-secret"));
    }

    @Test
    void failsFastAndNamesMapAliasWithMissingWebhookSecret() {
        runner.withPropertyValues(
                        "vietnam.zalo-oa.app-id=app",
                        "vietnam.zalo-oa.secret-key=app-secret",
                        "vietnam.zalo-oa.oa-id=",
                        "vietnam.zalo-oa.accounts.cskh.oa-id=oa-cskh",
                        "vietnam.zalo-oa.accounts.cskh.oa-secret-key=cskh-secret",
                        "vietnam.zalo-oa.accounts.marketing.oa-id=oa-marketing",
                        "vietnam.zalo-oa.webhook.enabled=true")
                .run(ctx -> assertThat(ctx).hasFailed().getFailure().rootCause()
                        .hasMessageContaining("vietnam.zalo-oa.accounts.marketing.oa-secret-key")
                        .hasMessageNotContaining("app-secret")
                        .hasMessageNotContaining("cskh-secret"));
    }

    @Test
    void customRegistryWithoutEveryWebhookSecretFailsFastWithAlias() {
        ZaloOaRegistry custom = ZaloOaRegistry.builder(List.of(
                        new ZaloAccountConfig("without-secret", "app", "secret", "oa", null)),
                new InMemoryZaloTokenStore()).build();

        runner.withBean(ZaloOaRegistry.class, () -> custom)
                .withPropertyValues("vietnam.zalo-oa.app-id=", "vietnam.zalo-oa.secret-key=",
                        "vietnam.zalo-oa.oa-id=", "vietnam.zalo-oa.webhook.enabled=true")
                .run(ctx -> assertThat(ctx).hasFailed().getFailure().rootCause()
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("without-secret"));
    }

    @Test
    void routerUsesTheApplicationClockAndConfiguredTolerance() {
        String body = userTextBody("oa");
        String signature = signature(body, "oa-secret", "1000");
        WebApplicationContextRunner tenMinutesLater = runner
                .withBean(Clock.class, () -> Clock.fixed(SENT_AT.plus(Duration.ofMinutes(10)), ZoneOffset.UTC))
                .withPropertyValues("vietnam.zalo-oa.webhook.enabled=true",
                        "vietnam.zalo-oa.oa-secret-key=oa-secret");

        tenMinutesLater.run(ctx -> assertThatThrownBy(() -> ctx.getBean(ZaloWebhookRouter.class)
                .route(body.getBytes(StandardCharsets.UTF_8), signature))
                .isInstanceOfSatisfying(ZaloWebhookRejectedException.class, exception -> assertThat(exception.reason())
                        .isEqualTo(ZaloWebhookRejectionReason.TIMESTAMP_OUT_OF_TOLERANCE)));
        tenMinutesLater.withPropertyValues("vietnam.zalo-oa.webhook.timestamp-tolerance=10m")
                .run(ctx -> assertThat(ctx.getBean(ZaloWebhookRouter.class)
                        .route(body.getBytes(StandardCharsets.UTF_8), signature))
                        .isInstanceOf(UserTextMessageEvent.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-5m"})
    void failsFastWhenTimestampToleranceIsNotPositive(String tolerance) {
        runner.withPropertyValues("vietnam.zalo-oa.webhook.enabled=true",
                        "vietnam.zalo-oa.oa-secret-key=oa-secret",
                        "vietnam.zalo-oa.webhook.timestamp-tolerance=" + tolerance)
                .run(ctx -> assertThat(ctx).hasFailed().getFailure().rootCause()
                        .isInstanceOf(ZaloException.class)
                        .hasMessageContaining("vietnam.zalo-oa.webhook.timestamp-tolerance"));
    }

    @Test
    void publishesEveryDeliveryUnlessTheApplicationProvidesADeduplicator() {
        List<ZaloWebhookEvent> published = new ArrayList<>();
        WebApplicationContextRunner webhook = runner
                .withBean(Clock.class, () -> Clock.fixed(SENT_AT, ZoneOffset.UTC))
                .withInitializer(ctx -> ctx.addApplicationListener(
                        (PayloadApplicationEvent<ZaloWebhookEvent> event) -> published.add(event.getPayload())))
                .withPropertyValues("vietnam.zalo-oa.webhook.enabled=true",
                        "vietnam.zalo-oa.oa-secret-key=oa-secret");

        webhook.run(ctx -> {
            assertThat(ctx).hasSingleBean(ZaloWebhookDeduplicator.class);
            deliverTwice(ctx.getBean(ZaloWebhookController.class));
            assertThat(published).hasSize(2);
        });
        published.clear();
        webhook.withBean("applicationDeduplicator", ZaloWebhookDeduplicator.class, InMemoryDeduplicator::new)
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(ZaloWebhookDeduplicator.class);
                    deliverTwice(ctx.getBean(ZaloWebhookController.class));
                    assertThat(published).hasSize(1);
                });
    }

    @Test
    void controllerPublishesAnEventAgainWhenItsFirstDeliveryFailed() throws Exception {
        String body = userTextBody("oa-2");
        List<Object> published = new ArrayList<>();
        MockMvc mockMvc = mockMvc(event -> {
            published.add(event);
            if (published.size() == 1) {
                throw new IllegalStateException("listener failed");
            }
        }, SENT_AT, new InMemoryDeduplicator());

        mockMvc.perform(signedRequest(body, "oa-secret-2")).andExpect(status().isInternalServerError());
        mockMvc.perform(signedRequest(body, "oa-secret-2")).andExpect(status().isOk());
        mockMvc.perform(signedRequest(body, "oa-secret-2")).andExpect(status().isOk());

        assertThat(published).hasSize(2);
    }

    @Test
    void controllerReturnsEmpty500WhenTheDeduplicatorFails() throws Exception {
        List<Object> published = new ArrayList<>();
        MockMvc mockMvc = mockMvc(published::add, SENT_AT, (event, handler) -> {
            throw new IllegalStateException("database is unavailable");
        });

        mockMvc.perform(signedRequest(userTextBody("oa-2"), "oa-secret-2"))
                .andExpect(status().isInternalServerError())
                .andExpect(emptyBody());

        assertThat(published).isEmpty();
    }

    @Test
    void controllerRoutesSecondAccountAndPublishesTypedEvent() throws Exception {
        String body = userTextBody("oa-2");
        AtomicReference<Object> published = new AtomicReference<>();
        MockMvc mockMvc = mockMvc(published::set);

        mockMvc.perform(signedRequest(body, "oa-secret-2").contentType("application/json;charset=UTF-8"))
                .andExpect(status().isOk())
                .andExpect(emptyBody());

        assertThat(published.get()).isInstanceOf(UserTextMessageEvent.class);
        assertThat(((UserTextMessageEvent) published.get()).oaId()).isEqualTo("oa-2");
    }

    @Test
    void controllerRejectsSignatureFromAnotherAccount() throws Exception {
        String body = userTextBody("oa-2");
        MockMvc mockMvc = mockMvc(event -> { });

        mockMvc.perform(signedRequest(body, "oa-secret-1"))
                .andExpect(status().isUnauthorized())
                .andExpect(emptyBody());
    }

    @Test
    void controllerRejectsReplayedRequestWithoutPublishingItAgain() throws Exception {
        String body = userTextBody("oa-2");
        AtomicReference<Object> published = new AtomicReference<>();

        mockMvc(published::set, SENT_AT.plus(Duration.ofMinutes(6)))
                .perform(signedRequest(body, "oa-secret-2"))
                .andExpect(status().isUnauthorized())
                .andExpect(emptyBody());

        assertThat(published.get()).isNull();
    }

    @Test
    void controllerAcceptsUnknownEventWithAnyOrMissingContentType() throws Exception {
        String body = eventBody("future_event", "1000", "oa-2");
        AtomicReference<Object> published = new AtomicReference<>();
        MockMvc mockMvc = mockMvc(published::set);

        mockMvc.perform(signedRequest(body, "oa-secret-2").contentType("application/octet-stream"))
                .andExpect(status().isOk());
        mockMvc.perform(signedRequest(body, "oa-secret-2"))
                .andExpect(status().isOk());

        assertThat(published.get()).isInstanceOf(UnknownZaloWebhookEvent.class);
    }

    @Test
    void controllerReturnsEmpty401ForMissingOrInvalidSignature() throws Exception {
        String body = userTextBody("oa-2");
        MockMvc mockMvc = mockMvc(event -> { });

        mockMvc.perform(post(WEBHOOK_PATH).content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(emptyBody());
        mockMvc.perform(post(WEBHOOK_PATH).content(body).header("X-ZEvent-Signature", "mac=bad"))
                .andExpect(status().isUnauthorized())
                .andExpect(emptyBody());
    }

    @Test
    void controllerReturnsEmpty400ForMalformedJsonOrTimestamp() throws Exception {
        MockMvc mockMvc = mockMvc(event -> { });
        String nonNumericTimestamp = eventBody("follow", "not-a-number", "oa-2");

        mockMvc.perform(post(WEBHOOK_PATH).content("sensitive-not-json")
                        .header("X-ZEvent-Signature", "mac=bad"))
                .andExpect(status().isBadRequest())
                .andExpect(emptyBody());
        mockMvc.perform(post(WEBHOOK_PATH).content("{}")
                        .header("X-ZEvent-Signature", "mac=bad"))
                .andExpect(status().isBadRequest())
                .andExpect(emptyBody());
        mockMvc.perform(signedRequest(nonNumericTimestamp, "oa-secret-2", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(emptyBody());
    }

    @Test
    void controllerReturnsEmpty400ForInvalidUtf8() throws Exception {
        MockMvc mockMvc = mockMvc(event -> { });

        mockMvc.perform(post(WEBHOOK_PATH).content(new byte[] {(byte) 0xc3, (byte) 0x28})
                        .header("X-ZEvent-Signature", "mac=bad"))
                .andExpect(status().isBadRequest())
                .andExpect(emptyBody());
    }

    @Test
    void controllerCatchesListenerFailureAndReturnsEmpty500() throws Exception {
        String body = userTextBody("oa-2");
        MockMvc mockMvc = mockMvc(event -> {
            throw new IllegalStateException("listener failed with sensitive details");
        });

        mockMvc.perform(signedRequest(body, "oa-secret-2"))
                .andExpect(status().isInternalServerError())
                .andExpect(emptyBody());
    }

    private static String signature(String body, String secret, String timestamp) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(("app" + body + timestamp + secret).getBytes(StandardCharsets.UTF_8));
            return "mac=" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static MockMvc mockMvc(ApplicationEventPublisher publisher) {
        return mockMvc(publisher, SENT_AT);
    }

    private static MockMvc mockMvc(ApplicationEventPublisher publisher, Instant now) {
        return mockMvc(publisher, now, ZaloWebhookDeduplicator.none());
    }

    private static MockMvc mockMvc(ApplicationEventPublisher publisher, Instant now,
                                   ZaloWebhookDeduplicator deduplicator) {
        ZaloOaRegistry registry = ZaloOaRegistry.builder(List.of(
                        new ZaloAccountConfig("first", "app", "app-secret", "oa-1", "oa-secret-1"),
                        new ZaloAccountConfig("second", "app", "app-secret", "oa-2", "oa-secret-2")),
                new InMemoryZaloTokenStore()).clock(Clock.fixed(now, ZoneOffset.UTC)).build();
        ZaloWebhookController controller = new ZaloWebhookController(
                new ZaloWebhookRouter(registry), publisher, deduplicator);
        return MockMvcBuilders.standaloneSetup(controller).build();
    }

    private static void deliverTwice(ZaloWebhookController controller) throws Exception {
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .addPlaceholderValue("vietnam.zalo-oa.webhook.path", WEBHOOK_PATH).build();
        for (int delivery = 0; delivery < 2; delivery++) {
            mockMvc.perform(signedRequest(userTextBody("oa"), "oa-secret"))
                    .andExpect(status().isOk())
                    .andExpect(emptyBody());
        }
    }

    private static ResultMatcher emptyBody() {
        return result -> assertThat(result.getResponse().getContentAsByteArray()).isEmpty();
    }

    private static MockHttpServletRequestBuilder signedRequest(String body, String secret) {
        return signedRequest(body, secret, "1000");
    }

    private static MockHttpServletRequestBuilder signedRequest(String body, String secret, String timestamp) {
        return post(WEBHOOK_PATH).content(body)
                .header("X-ZEvent-Signature", signature(body, secret, timestamp));
    }

    private static String userTextBody(String oaId) {
        return "{\"app_id\":\"app\",\"oa_id\":\"" + oaId + "\",\"sender\":{\"id\":\"user\"},"
                + "\"recipient\":{\"id\":\"" + oaId + "\"},\"event_name\":\"user_send_text\","
                + "\"message\":{\"msg_id\":\"m1\",\"text\":\"Xin chào 👋\"},\"timestamp\":\"1000\"}";
    }

    private static String eventBody(String eventName, String timestamp, String oaId) {
        return "{\"app_id\":\"app\",\"oa_id\":\"" + oaId + "\",\"sender\":{\"id\":\"user\"},"
                + "\"recipient\":{\"id\":\"" + oaId + "\"},\"event_name\":\"" + eventName
                + "\",\"timestamp\":\"" + timestamp + "\"}";
    }

    private static final class InMemoryDeduplicator implements ZaloWebhookDeduplicator {

        private final Set<String> handledKeys = new HashSet<>();

        @Override
        public void handleOnce(ZaloWebhookEvent event, Runnable handler) {
            if (handledKeys.contains(event.idempotencyKey())) {
                return;
            }
            handler.run();
            handledKeys.add(event.idempotencyKey());
        }
    }
}
