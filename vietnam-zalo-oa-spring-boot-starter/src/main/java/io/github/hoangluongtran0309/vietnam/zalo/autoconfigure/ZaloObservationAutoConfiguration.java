package io.github.hoangluongtran0309.vietnam.zalo.autoconfigure;

import io.github.hoangluongtran0309.vietnam.zalo.ZaloObserver;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * Reports requests to Zalo and refused webhooks through Micrometer Observation when the application has an
 * {@link ObservationRegistry}, for example from Spring Boot Actuator.
 */
@AutoConfiguration(afterName =
        "org.springframework.boot.micrometer.observation.autoconfigure.ObservationAutoConfiguration")
@ConditionalOnClass(ObservationRegistry.class)
@ConditionalOnBean(ObservationRegistry.class)
@ConditionalOnProperty(prefix = "vietnam.zalo-oa", name = "enabled", matchIfMissing = true)
public class ZaloObservationAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    ZaloObserver zaloObserver(ObservationRegistry observationRegistry) {
        return new MicrometerZaloObserver(observationRegistry);
    }
}
