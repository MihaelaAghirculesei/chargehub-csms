package io.github.mihaelaaghirculesei.csms;

import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/** Looks for failed events that are due on every instance; each attempt is claimed by one. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties(EventRedeliveryProperties.class)
class EventRedeliveryConfiguration implements SchedulingConfigurer {

  private final FailedEventRedelivery redelivery;
  private final Duration interval;

  EventRedeliveryConfiguration(
      FailedEventRedelivery redelivery, EventRedeliveryProperties properties) {
    this.redelivery = redelivery;
    this.interval = properties.checkInterval();
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar registrar) {
    registrar.addFixedDelayTask(new FixedDelayTask(redelivery::run, interval, interval));
  }
}
