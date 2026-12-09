package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import java.time.Duration;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/** Runs the release of stale holds on every instance; the release itself is safe to repeat. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class StaleHoldReleaseScheduling implements SchedulingConfigurer {

  private final StaleHoldRelease release;
  private final Duration interval;

  StaleHoldReleaseScheduling(StaleHoldRelease release, PreAuthorizationProperties properties) {
    this.release = release;
    this.interval = properties.releaseCheckInterval();
  }

  // The first run waits one interval too, so tests that run it themselves are not raced by it.
  @Override
  public void configureTasks(ScheduledTaskRegistrar registrar) {
    registrar.addFixedDelayTask(new FixedDelayTask(release::run, interval, interval));
  }
}
