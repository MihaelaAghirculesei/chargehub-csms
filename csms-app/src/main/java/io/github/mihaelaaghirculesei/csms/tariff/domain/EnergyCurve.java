package io.github.mihaelaaghirculesei.csms.tariff.domain;

import io.github.mihaelaaghirculesei.csms.shared.Energy;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The energy register of a session over time: meter start when it started, the readings in between,
 * meter stop when it stopped. It tells how much energy was delivered between two moments, so a
 * session that crosses tariff bands is priced by where the energy really went, not by time alone.
 *
 * <p>The curve never goes down and ends at meter stop. A reading lower than the one before it
 * (docs/adr/0018) or above meter stop is held at the nearest allowed value, so no interval gets
 * negative energy and the intervals of a session always add up to its total.
 */
public final class EnergyCurve {

  /** A reading of the energy register of the whole connector, by the clock of the station. */
  public record Reading(Instant sampledAt, long wattHours) {}

  private record Point(Instant at, long wattHours) {}

  // Apart from the points: a session that stops when it starts has one point, already at stop.
  private final long meterStart;
  private final List<Point> points;

  private EnergyCurve(long meterStart, List<Point> points) {
    this.meterStart = meterStart;
    this.points = List.copyOf(points);
  }

  /**
   * The curve of one session. Readings outside the session are ignored. A stop before the start,
   * which a wrong clock can produce, is taken as a stop at the start.
   */
  public static EnergyCurve of(
      Instant startedAt,
      long meterStart,
      List<Reading> readings,
      Instant stoppedAt,
      long meterStop) {
    Instant end = stoppedAt.isBefore(startedAt) ? startedAt : stoppedAt;
    long top = Math.max(meterStart, meterStop);
    List<Point> points = new ArrayList<>();
    points.add(new Point(startedAt, meterStart));
    readings.stream()
        .filter(reading -> reading.sampledAt().isAfter(startedAt))
        .filter(reading -> reading.sampledAt().isBefore(end))
        .sorted(Comparator.comparing(Reading::sampledAt))
        .forEach(reading -> add(points, reading.sampledAt(), reading.wattHours(), top));
    add(points, end, top, top);
    return new EnergyCurve(meterStart, points);
  }

  // Held between the last point and the top, so the curve never goes down nor past meter stop.
  private static void add(List<Point> points, Instant at, long wattHours, long top) {
    Point last = points.getLast();
    long held = Math.min(Math.max(wattHours, last.wattHours()), top);
    if (at.equals(last.at())) {
      points.set(points.size() - 1, new Point(at, held));
    } else {
      points.add(new Point(at, held));
    }
  }

  /** All the energy of the session: meter stop minus meter start, or none if it went down. */
  public Energy total() {
    return new Energy(points.getLast().wattHours() - meterStart);
  }

  /**
   * The energy delivered from one moment to another; moments outside the session add nothing.
   *
   * @throws IllegalArgumentException when {@code to} is before {@code from}
   */
  public Energy between(Instant from, Instant to) {
    if (to.isBefore(from)) {
      throw new IllegalArgumentException("Interval ends before it starts: " + from + " to " + to);
    }
    return new Energy(registerAt(to) - registerAt(from));
  }

  /**
   * The register at a moment, interpolated linearly between the two points around it and rounded
   * down. Rounding the points, not the intervals, makes the energy of intervals that follow each
   * other add up exactly.
   */
  private long registerAt(Instant moment) {
    Point first = points.getFirst();
    Point last = points.getLast();
    // Up to the start included: intervals are half open, so what the start delivers belongs to
    // the interval that begins there.
    if (!moment.isAfter(first.at())) {
      return meterStart;
    }
    if (!moment.isBefore(last.at())) {
      return last.wattHours();
    }
    Point before = first;
    for (Point after : points) {
      if (after.at().isAfter(moment)) {
        return before.wattHours() + share(before, after, moment);
      }
      before = after;
    }
    return last.wattHours();
  }

  // In nanoseconds and BigInteger: Wh times nanoseconds overflows a long for long sessions.
  private static long share(Point before, Point after, Instant moment) {
    BigInteger rise = BigInteger.valueOf(after.wattHours() - before.wattHours());
    BigInteger elapsed = BigInteger.valueOf(Duration.between(before.at(), moment).toNanos());
    BigInteger span = BigInteger.valueOf(Duration.between(before.at(), after.at()).toNanos());
    return rise.multiply(elapsed).divide(span).longValueExact();
  }
}
