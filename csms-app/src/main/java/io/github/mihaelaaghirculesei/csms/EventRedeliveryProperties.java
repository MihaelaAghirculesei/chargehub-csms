package io.github.mihaelaaghirculesei.csms;

import java.time.Duration;
import java.time.Instant;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * When an event whose listener failed is delivered again while the application runs
 * (docs/adr/0034). The wait doubles after each attempt, so a listener that fails because the
 * database or Stripe is away is not hammered while it is away.
 *
 * @param firstDelay the wait after the failure, before the first attempt
 * @param maxDelay the longest wait between two attempts
 * @param maxAttempts after this many attempts the event waits for the next start of the application
 * @param checkInterval how often events that are due are looked for
 */
@ConfigurationProperties("chargehub.events.redelivery")
record EventRedeliveryProperties(
    @DefaultValue("10s") Duration firstDelay,
    @DefaultValue("10m") Duration maxDelay,
    @DefaultValue("10") int maxAttempts,
    @DefaultValue("10s") Duration checkInterval) {

  EventRedeliveryProperties {
    if (!firstDelay.isPositive() || maxDelay.compareTo(firstDelay) < 0) {
      throw new IllegalArgumentException(
          "chargehub.events.redelivery needs 0 < first-delay <= max-delay");
    }
    if (maxAttempts < 1 || !checkInterval.isPositive()) {
      throw new IllegalArgumentException(
          "chargehub.events.redelivery needs a positive max-attempts and check-interval");
    }
  }

  /** The wait before the next attempt, after {@code attempts} attempts already made. */
  Duration delayAfter(int attempts) {
    // Past 30 doublings any first delay is beyond the longest wait; this also avoids overflow.
    if (attempts >= 30) {
      return maxDelay;
    }
    Duration delay = firstDelay.multipliedBy(1L << attempts);
    return delay.compareTo(maxDelay) > 0 ? maxDelay : delay;
  }

  /**
   * @param attempts attempts already made after the first delivery
   * @param last when the event was last delivered, by the first delivery or by an attempt
   */
  boolean due(int attempts, Instant last, Instant now) {
    return attempts < maxAttempts && !now.isBefore(last.plus(delayAfter(attempts)));
  }
}
