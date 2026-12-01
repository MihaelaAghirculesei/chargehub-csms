package io.github.mihaelaaghirculesei.csms.tariff.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RestrictionsTest {

  // 2026-12-01 is a Tuesday.
  @ParameterizedTest(name = "{0}-{1} at {2}: {3}")
  @CsvSource(
      nullValues = "-",
      value = {
        "08:00, 22:00, 08:00, true",
        "08:00, 22:00, 21:59, true",
        "08:00, 22:00, 22:00, false",
        "08:00, 22:00, 07:59, false",
        "22:00, 06:00, 23:30, true",
        "22:00, 06:00, 05:59, true",
        "22:00, 06:00, 12:00, false",
        "18:00, -, 23:59, true",
        "18:00, -, 17:59, false",
        "-, 07:00, 00:00, true",
        "-, 07:00, 07:00, false",
        "-, -, 12:00, true"
      })
  void appliesFromTheStartTimeUntilTheEndTime(
      @Nullable LocalTime start, @Nullable LocalTime end, LocalTime time, boolean applies) {
    Restrictions restrictions = new Restrictions(start, end, Set.of());

    assertThat(
            restrictions.matches(LocalDateTime.of(2026, 12, 1, time.getHour(), time.getMinute())))
        .isEqualTo(applies);
  }

  @ParameterizedTest(name = "on day {0} of December: {1}")
  @CsvSource({"1, true", "2, false", "5, true", "6, false"})
  void appliesOnlyOnItsDays(int dayOfMonth, boolean applies) {
    Restrictions restrictions =
        new Restrictions(null, null, Set.of(DayOfWeek.TUESDAY, DayOfWeek.SATURDAY));

    assertThat(restrictions.matches(LocalDateTime.of(2026, 12, dayOfMonth, 12, 0)))
        .isEqualTo(applies);
  }
}
