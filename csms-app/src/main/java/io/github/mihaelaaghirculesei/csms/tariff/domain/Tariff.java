package io.github.mihaelaaghirculesei.csms.tariff.domain;

import io.github.mihaelaaghirculesei.csms.shared.Energy;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/**
 * A time-of-use tariff, after the Tariff module of OCPI 2.2.1 (docs/adr/0021). For each moment of a
 * session, each kind of price comes from the first element whose restrictions match that moment and
 * that has a price of that kind.
 *
 * @param zone the time zone the restrictions are read in
 * @param validFrom the first moment the tariff applies, included
 * @param validUntil the moment it stops applying, excluded; null, until further notice
 * @param elements in order of precedence
 */
public record Tariff(
    String id,
    Currency currency,
    ZoneId zone,
    Instant validFrom,
    @Nullable Instant validUntil,
    List<TariffElement> elements) {

  private static final BigDecimal NANOS_PER_HOUR =
      BigDecimal.valueOf(Duration.ofHours(1).toNanos());
  // Hours of charging are rarely a finite decimal; far more digits than a cent needs, then rounded
  // once with Money.round.
  private static final int HOURS_SCALE = 20;

  public Tariff {
    // Refuses a currency without cents, as Money does.
    Money.zero(currency);
    if (validUntil != null && !validUntil.isAfter(validFrom)) {
      throw new IllegalArgumentException("Tariff " + id + " ends before it starts");
    }
    elements = List.copyOf(elements);
    if (elements.isEmpty()) {
      throw new IllegalArgumentException("Tariff " + id + " has no elements");
    }
  }

  public boolean isValidAt(Instant moment) {
    return !moment.isBefore(validFrom) && (validUntil == null || moment.isBefore(validUntil));
  }

  /**
   * The price of a session without VAT. The session is cut wherever the applying element may
   * change; the energy of each part comes from the curve and its time from the instants, so a
   * change to or from summer time counts the hours that really passed.
   */
  public SessionPrice price(Instant startedAt, Instant stoppedAt, EnergyCurve curve) {
    Instant stop = stoppedAt.isBefore(startedAt) ? startedAt : stoppedAt;
    List<Instant> cuts = cuts(startedAt, stop);
    Map<BigDecimal, Long> wattHoursByPrice = new LinkedHashMap<>();
    Map<BigDecimal, Long> nanosByPrice = new LinkedHashMap<>();
    long energySoFar = 0;
    for (int i = 1; i < cuts.size(); i++) {
      Instant from = cuts.get(i - 1);
      Instant to = cuts.get(i);
      LocalDateTime local = LocalDateTime.ofInstant(from, zone);
      // The last part takes what is left, so a session that stops when it starts is billed too.
      long wattHours =
          i == cuts.size() - 1
              ? curve.total().wattHours() - energySoFar
              : curve.between(from, to).wattHours();
      energySoFar += wattHours;
      long nanos = Duration.between(from, to).toNanos();
      component(PriceComponent.Type.ENERGY, local)
          .ifPresent(c -> wattHoursByPrice.merge(c.price(), wattHours, Long::sum));
      component(PriceComponent.Type.TIME, local)
          .ifPresent(c -> nanosByPrice.merge(c.price(), nanos, Long::sum));
    }

    List<CostLine> lines = new ArrayList<>();
    wattHoursByPrice.forEach((price, wattHours) ->
        lines.add(line(PriceComponent.Type.ENERGY, price, new Energy(wattHours).kilowattHours())));
    nanosByPrice.forEach((price, nanos) ->
        lines.add(
            line(
                PriceComponent.Type.TIME,
                price,
                BigDecimal.valueOf(nanos)
                    .divide(NANOS_PER_HOUR, HOURS_SCALE, RoundingMode.HALF_UP))));
    component(PriceComponent.Type.FLAT, LocalDateTime.ofInstant(startedAt, zone))
        .ifPresent(c -> lines.add(line(PriceComponent.Type.FLAT, c.price(), BigDecimal.ONE)));
    lines.removeIf(line -> line.quantity().signum() == 0);

    Money total = lines.stream().map(CostLine::amount).reduce(Money.zero(currency), Money::plus);
    return new SessionPrice(lines, total);
  }

  private CostLine line(PriceComponent.Type type, BigDecimal price, BigDecimal quantity) {
    return new CostLine(
        type, price, readable(quantity), Money.round(price.multiply(quantity), currency));
  }

  // 10.000 kWh reads 10, not 1E+1.
  private static BigDecimal readable(BigDecimal quantity) {
    BigDecimal stripped = quantity.stripTrailingZeros();
    return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
  }

  // The first element that matches and has this kind of price, as OCPI 2.2.1 reads a tariff.
  private Optional<PriceComponent> component(PriceComponent.Type type, LocalDateTime moment) {
    return elements.stream()
        .filter(element -> element.restrictions().matches(moment))
        .map(element -> element.component(type))
        .flatMap(Optional::stream)
        .findFirst();
  }

  /**
   * The start, every moment in between where the applying element may change, and the stop. Those
   * moments are each time of day a band starts or ends and each midnight, with both offsets where
   * the clock goes back and a time of day happens twice, and each change of offset itself, where
   * the local time jumps over or back across a band.
   */
  private List<Instant> cuts(Instant start, Instant stop) {
    Set<LocalTime> times = new HashSet<>(Set.of(LocalTime.MIDNIGHT));
    for (TariffElement element : elements) {
      addIfPresent(times, element.restrictions().startTime());
      addIfPresent(times, element.restrictions().endTime());
    }
    TreeSet<Instant> inside = new TreeSet<>();
    LocalDate last = LocalDate.ofInstant(stop, zone).plusDays(1);
    for (LocalDate day = LocalDate.ofInstant(start, zone).minusDays(1);
        !day.isAfter(last);
        day = day.plusDays(1)) {
      for (LocalTime time : times) {
        ZonedDateTime moment = ZonedDateTime.of(day, time, zone);
        inside.add(moment.withEarlierOffsetAtOverlap().toInstant());
        inside.add(moment.withLaterOffsetAtOverlap().toInstant());
      }
    }
    ZoneRules rules = zone.getRules();
    for (ZoneOffsetTransition change = rules.nextTransition(start);
        change != null && change.getInstant().isBefore(stop);
        change = rules.nextTransition(change.getInstant())) {
      inside.add(change.getInstant());
    }
    List<Instant> cuts = new ArrayList<>();
    cuts.add(start);
    cuts.addAll(inside.subSet(start, false, stop, false));
    cuts.add(stop);
    return cuts;
  }

  private static void addIfPresent(Set<LocalTime> times, @Nullable LocalTime time) {
    if (time != null) {
      times.add(time);
    }
  }
}
