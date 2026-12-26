package io.github.hoangluongtran0309.vietnam.zalo.autoconfigure;

import io.github.hoangluongtran0309.vietnam.zalo.ZaloApiException;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloObserver;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloOperation;
import io.github.hoangluongtran0309.vietnam.zalo.ZaloRequestOutcome;
import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class MicrometerZaloObserverTest {

    private final ObservationRegistry registry = ObservationRegistry.create();
    private final ZaloObserver observer = new MicrometerZaloObserver(registry);
    private Observation.Context stopped;

    @BeforeEach
    void recordStoppedObservation() {
        registry.observationConfig().observationHandler(new ObservationHandler<>() {
            @Override public void onStop(Observation.Context context) {
                stopped = context;
            }

            @Override public boolean supportsContext(Observation.Context context) {
                return true;
            }
        });
    }

    @Test
    void makesTheRequestTheCurrentObservationWhileItRuns() {
        ZaloObserver.RequestObservation request = observer.requestStarted(ZaloOperation.SEND_CONSULTATION_TEXT);

        assertThat(registry.getCurrentObservation().getContext().getName()).isEqualTo("zalo.client.requests");
        request.finished(ZaloRequestOutcome.SUCCESS, null);
        assertThat(registry.getCurrentObservation()).isNull();
        assertThat(stopped.getContextualName()).isEqualTo("zalo send_consultation_text");
        assertThat(stopped.getError()).isNull();
    }

    @Test
    void keepsTextFromZaloOutOfTheObservation() {
        ZaloApiException error = new ZaloApiException("send", 200, -1, "84912345678 cannot receive messages");

        observer.requestStarted(ZaloOperation.SEND_ZBS_TEMPLATE).finished(ZaloRequestOutcome.REJECTED, error);

        assertThat(stopped.getError()).isExactlyInstanceOf(ZaloApiException.class)
                .hasMessageContaining("Zalo error -1").hasNoCause();
        assertThat(stopped.getError().getMessage()).doesNotContain("84912345678");
        assertThat(stopped.getAllKeyValues()).containsExactlyInAnyOrder(
                KeyValue.of("operation", "send_zbs_template"), KeyValue.of("outcome", "rejected"));
    }

    @Test
    void keepsTheCauseOfARequestWithoutAResponse() {
        ZaloApiException error = new ZaloApiException("send", "I/O error", new IOException("connection reset"));

        observer.requestStarted(ZaloOperation.SEND_ZBS_TEMPLATE).finished(ZaloRequestOutcome.UNKNOWN, error);

        assertThat(stopped.getError()).isSameAs(error);
    }
}
