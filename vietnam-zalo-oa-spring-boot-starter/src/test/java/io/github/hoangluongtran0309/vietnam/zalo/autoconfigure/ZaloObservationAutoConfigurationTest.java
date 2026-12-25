package io.github.hoangluongtran0309.vietnam.zalo.autoconfigure;

import io.github.hoangluongtran0309.vietnam.zalo.ZaloConsultationTextRequest;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloObserver;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloOaClient;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloOaRegistry;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloOperation;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloOAuthClient;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloToken;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloTokenStore;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloWebhookRejectedException;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloWebhookRouter;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloZbsClient;
import io.github.hoangluongtran0309.vietnam.zalo.ZbsPhoneTemplateRequest;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.simple.SimpleMetricsExportAutoConfiguration;
import org.springframework.boot.micrometer.observation.autoconfigure.ObservationAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ZaloObservationAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    ZaloOaAutoConfiguration.class, ZaloObservationAutoConfiguration.class))
            .withBean("zaloHttpClient", HttpClient.class, ZaloOaAutoConfigurationTest.RecordingHttpClient::new)
            .withPropertyValues("vietnam.zalo-oa.app-id=app", "vietnam.zalo-oa.secret-key=app-secret",
                    "vietnam.zalo-oa.oa-id=oa", "vietnam.zalo-oa.oa-secret-key=oa-secret",
                    "vietnam.zalo-oa.webhook.enabled=true");

    private final ApplicationContextRunner actuator = runner.withConfiguration(AutoConfigurations.of(
            ObservationAutoConfiguration.class, MetricsAutoConfiguration.class,
            CompositeMeterRegistryAutoConfiguration.class, SimpleMetricsExportAutoConfiguration.class));

    @Test
    void countsAndTimesRequestsByOperationAndOutcome() {
        actuator.run(ctx -> {
            ctx.getBean(ZaloOAuthClient.class).exchangeAuthorizationCode("code", "verifier");
            useExpiredToken(ctx);
            sendMessages(ctx);

            assertThat(requests(ctx, "exchange_authorization_code")).isOne();
            assertThat(requests(ctx, "refresh_token")).isOne();
            assertThat(requests(ctx, "send_consultation_text")).isOne();
            assertThat(requests(ctx, "send_zbs_template")).isOne();
        });
    }

    @Test
    void countsRefusedWebhooksByReason() {
        actuator.run(ctx -> {
            refuseWebhook(ctx);

            assertThat(ctx.getBean(MeterRegistry.class).get("zalo.webhook.rejections")
                    .tag("reason", "invalid_signature").timer().count()).isOne();
        });
    }

    @Test
    void usesOnlyTagsWithAFixedSetOfValues() {
        actuator.run(ctx -> {
            useExpiredToken(ctx);
            sendMessages(ctx);
            refuseWebhook(ctx);

            List<Meter.Id> meters = ctx.getBean(MeterRegistry.class).getMeters().stream()
                    .map(Meter::getId).filter(id -> id.getName().startsWith("zalo.")).toList();
            assertThat(meters).flatExtracting(Meter.Id::getTags).extracting(Tag::getKey)
                    .containsOnly("operation", "outcome", "error", "reason");
            assertThat(meters).flatExtracting(Meter.Id::getTags).extracting(Tag::getValue)
                    .containsOnly("refresh_token", "send_consultation_text", "send_zbs_template", "success",
                            "invalid_signature", "none");
        });
    }

    @Test
    void canBeDisabledWithTheObservationPropertyOfSpringBoot() {
        actuator.withPropertyValues("management.observations.enable.zalo=false").run(ctx -> {
            useExpiredToken(ctx);
            sendMessages(ctx);
            refuseWebhook(ctx);

            assertThat(ctx.getBean(MeterRegistry.class).getMeters())
                    .noneMatch(meter -> meter.getId().getName().startsWith("zalo."));
        });
    }

    @Test
    void isNotRegisteredWithoutAnObservationRegistry() {
        runner.run(ctx -> {
            assertThat(ctx).hasNotFailed().doesNotHaveBean(ZaloObserver.class);
            useExpiredToken(ctx);
            sendMessages(ctx);
        });
    }

    @Test
    void isNotRegisteredWithoutMicrometerOnTheClasspath() {
        runner.withClassLoader(new FilteredClassLoader("io.micrometer")).run(ctx -> {
            assertThat(ctx).hasNotFailed().doesNotHaveBean(ZaloObservationAutoConfiguration.class);
            assertThat(ctx).hasSingleBean(ZaloOaRegistry.class);
        });
    }

    @Test
    void isNotRegisteredWhenZaloIsDisabled() {
        actuator.withPropertyValues("vietnam.zalo-oa.enabled=false")
                .run(ctx -> assertThat(ctx).hasNotFailed().doesNotHaveBean(ZaloObserver.class));
    }

    @Test
    void applicationObserverWinsAndReceivesEveryRequest() {
        List<ZaloOperation> operations = new ArrayList<>();
        ZaloObserver custom = new ZaloObserver() {
            @Override public RequestObservation requestStarted(ZaloOperation operation) {
                operations.add(operation);
                return ZaloObserver.super.requestStarted(operation);
            }
        };

        actuator.withBean(ZaloObserver.class, () -> custom).run(ctx -> {
            assertThat(ctx.getBean(ZaloObserver.class)).isSameAs(custom);
            ctx.getBean(ZaloOAuthClient.class).exchangeAuthorizationCode("code", "verifier");
            useExpiredToken(ctx);
            sendMessages(ctx);
            assertThat(operations).containsExactly(ZaloOperation.EXCHANGE_AUTHORIZATION_CODE,
                    ZaloOperation.REFRESH_TOKEN, ZaloOperation.SEND_CONSULTATION_TEXT,
                    ZaloOperation.SEND_ZBS_TEMPLATE);
        });
    }

    private static long requests(ApplicationContext context, String operation) {
        return context.getBean(MeterRegistry.class).get("zalo.client.requests")
                .tags("operation", operation, "outcome", "success", "error", "none").timer().count();
    }

    private static void useExpiredToken(ApplicationContext context) {
        context.getBean(ZaloTokenStore.class).save("oa", new ZaloToken("access", "refresh", Instant.EPOCH));
    }

    private static void sendMessages(ApplicationContext context) {
        context.getBean(ZaloOaClient.class)
                .sendConsultationText(new ZaloConsultationTextRequest("user-1", "Xin chào"));
        context.getBean(ZaloZbsClient.class).sendTemplateByPhone(
                new ZbsPhoneTemplateRequest("84912345678", "template", Map.of(), "tracking"));
    }

    private static void refuseWebhook(ApplicationContext context) {
        String body = "{\"app_id\":\"app\",\"oa_id\":\"oa\",\"event_name\":\"follow\",\"timestamp\":\"1000\"}";
        assertThatThrownBy(() -> context.getBean(ZaloWebhookRouter.class)
                .route(body.getBytes(StandardCharsets.UTF_8), "mac=bad"))
                .isInstanceOf(ZaloWebhookRejectedException.class);
    }
}
