package pt.layerone.membiq;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Background tasks (outbox worker, cleanup). Tests turn them off and drive the workers directly. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "membiq.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class SchedulingConfig {

}
