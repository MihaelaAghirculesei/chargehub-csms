package io.github.mihaelaaghirculesei.csms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class EventRedeliveryPropertiesTest {

  private static final Instant FAILED_AT = Instant.parse("2026-12-30T10:00:00Z");

  private final EventRedeliveryProperties properties =
      new EventRedeliveryProperties(
          Duration.ofSeconds(10), Duration.ofMinutes(10), 10, Duration.ofSeconds(10));

  @Test
  void doublesTheWaitAfterEachAttemptUpToTheLongest() {
    assertThat(properties.delayAfter(0)).isEqualTo(Duration.ofSeconds(10));
    assertThat(properties.delayAfter(1)).isEqualTo(Duration.ofSeconds(20));
    assertThat(properties.delayAfter(5)).isEqualTo(Duration.ofSeconds(320));
    assertThat(properties.delayAfter(6)).isEqualTo(Duration.ofMinutes(10));
    assertThat(properties.delayAfter(Integer.MAX_VALUE)).isEqualTo(Duration.ofMinutes(10));
  }

  @Test
  void isDueOnceTheWaitHasPassed() {
    assertThat(properties.due(0, FAILED_AT, FAILED_AT.plusSeconds(9))).isFalse();
    assertThat(properties.due(0, FAILED_AT, FAILED_AT.plusSeconds(10))).isTrue();
    assertThat(properties.due(3, FAILED_AT, FAILED_AT.plusSeconds(79))).isFalse();
    assertThat(properties.due(3, FAILED_AT, FAILED_AT.plusSeconds(80))).isTrue();
  }

  @Test
  void isNeverDueAfterTheLastAttempt() {
    assertThat(properties.due(9, FAILED_AT, FAILED_AT.plus(Duration.ofHours(1)))).isTrue();
    assertThat(properties.due(10, FAILED_AT, FAILED_AT.plus(Duration.ofDays(1)))).isFalse();
  }

  @Test
  void rejectsALongestWaitShorterThanTheFirst() {
    assertThatThrownBy(() ->
            new EventRedeliveryProperties(
                Duration.ofMinutes(1), Duration.ofSeconds(10), 10, Duration.ofSeconds(10)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void rejectsNoAttemptAtAll() {
    assertThatThrownBy(() ->
            new EventRedeliveryProperties(
                Duration.ofSeconds(10), Duration.ofMinutes(10), 0, Duration.ofSeconds(10)))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
