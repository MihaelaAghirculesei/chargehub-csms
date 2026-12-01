package io.github.mihaelaaghirculesei.csms.tariff.domain;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * When a tariff element applies, in the local time of its tariff, as in the TariffRestrictions of
 * OCPI 2.2.1. Limits on energy, power and duration are not supported.
 *
 * @param startTime from this time of day, included; null, from midnight
 * @param endTime until this time of day, excluded; before the start time, the band goes on past
 *     midnight; null, until midnight
 * @param daysOfWeek the days of the moment itself; empty, every day
 */
public record Restrictions(
    @Nullable LocalTime startTime, @Nullable LocalTime endTime, Set<DayOfWeek> daysOfWeek) {

  public static final Restrictions NONE = new Restrictions(null, null, Set.of());

  public Restrictions {
    daysOfWeek = Set.copyOf(daysOfWeek);
  }

  boolean matches(LocalDateTime moment) {
    return (daysOfWeek.isEmpty() || daysOfWeek.contains(moment.getDayOfWeek()))
        && matchesTime(moment.toLocalTime());
  }

  private boolean matchesTime(LocalTime time) {
    boolean afterStart = startTime == null || !time.isBefore(startTime);
    boolean beforeEnd = endTime == null || time.isBefore(endTime);
    if (startTime != null && endTime != null && endTime.isBefore(startTime)) {
      return afterStart || beforeEnd;
    }
    return afterStart && beforeEnd;
  }
}
