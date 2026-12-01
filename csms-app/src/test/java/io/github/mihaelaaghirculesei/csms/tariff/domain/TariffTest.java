package io.github.mihaelaaghirculesei.csms.tariff.domain;

import static io.github.mihaelaaghirculesei.csms.tariff.domain.PriceComponent.Type.ENERGY;
import static io.github.mihaelaaghirculesei.csms.tariff.domain.PriceComponent.Type.FLAT;
import static io.github.mihaelaaghirculesei.csms.tariff.domain.PriceComponent.Type.TIME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mihaelaaghirculesei.csms.shared.Money;
import io.github.mihaelaaghirculesei.csms.tariff.domain.EnergyCurve.Reading;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Currency;
import java.util.List;
import java.util.Set;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;

class TariffTest {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final Currency EUR = Currency.getInstance("EUR");

  @Test
  void pricesEnergyTimeAndAFlatFee() {
    Tariff tariff = tariff(element(Restrictions.NONE, energy("0.39"), time("1.20"), flat("0.50")));
    Instant start = Instant.parse("2026-11-30T10:00:00Z");
    Instant stop = Instant.parse("2026-11-30T11:30:00Z");

    SessionPrice price = tariff.price(start, stop, curve(start, 0, stop, 12_345));

    // 0.39 x 12.345 kWh is 4.81455, rounded once.
    assertThat(price.lines())
        .extracting(CostLine::type, CostLine::quantity, CostLine::amount)
        .containsExactly(
            tuple(ENERGY, "12.345", 481), tuple(TIME, "1.5", 180), tuple(FLAT, "1", 50));
    assertThat(price.total()).isEqualTo(euros(711));
  }

  @Test
  void splitsASessionThatCrossesTwoBandsByItsReadings() {
    Tariff tariff =
        tariff(
            element(band("08:00", "22:00"), energy("0.39")),
            element(Restrictions.NONE, energy("0.29")));
    // 21:00 to 23:00 in Berlin: 15 kWh in the day band, only 5 kWh in the night band. Split by
    // time, it would be 10 kWh each and 6.80 EUR.
    Instant start = Instant.parse("2026-11-30T20:00:00Z");
    Instant stop = Instant.parse("2026-11-30T22:00:00Z");
    EnergyCurve curve =
        EnergyCurve.of(
            start,
            0,
            List.of(new Reading(Instant.parse("2026-11-30T21:00:00Z"), 15_000)),
            stop,
            20_000);

    SessionPrice price = tariff.price(start, stop, curve);

    assertThat(price.lines())
        .extracting(CostLine::price, CostLine::amount)
        .containsExactly(
            Tuple.tuple(new BigDecimal("0.39"), euros(585)),
            Tuple.tuple(new BigDecimal("0.29"), euros(145)));
    assertThat(price.total()).isEqualTo(euros(730));
  }

  @Test
  void takesEachKindOfPriceFromTheFirstElementThatHasIt() {
    Tariff tariff =
        tariff(
            element(
                new Restrictions(null, null, Set.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)),
                energy("0.25")),
            element(Restrictions.NONE, energy("0.39"), time("1.20")));
    // A Saturday: energy from the weekend element, time from the next one, which has it.
    Instant start = Instant.parse("2026-11-28T09:00:00Z");
    Instant stop = Instant.parse("2026-11-28T10:00:00Z");

    SessionPrice price = tariff.price(start, stop, curve(start, 0, stop, 10_000));

    assertThat(price.lines())
        .extracting(CostLine::type, CostLine::quantity, CostLine::amount)
        .containsExactly(tuple(ENERGY, "10", 250), tuple(TIME, "1", 120));
  }

  @Test
  void appliesABandThatGoesOnPastMidnight() {
    Tariff tariff =
        tariff(
            element(band("22:00", "06:00"), energy("0.29")),
            element(Restrictions.NONE, energy("0.39")));
    // 05:00 to 07:00 in Berlin, 1 kWh in each hour.
    Instant start = Instant.parse("2026-12-01T04:00:00Z");
    Instant stop = Instant.parse("2026-12-01T06:00:00Z");

    SessionPrice price = tariff.price(start, stop, curve(start, 0, stop, 2000));

    assertThat(price.lines())
        .extracting(CostLine::price, CostLine::quantity)
        .containsExactly(
            Tuple.tuple(new BigDecimal("0.29"), BigDecimal.ONE),
            Tuple.tuple(new BigDecimal("0.39"), BigDecimal.ONE));
  }

  @Test
  void countsTheHoursThatReallyPassedWhenTheClockGoesForward() {
    Tariff tariff = tariff(element(Restrictions.NONE, time("1.20")));
    // Last Sunday of March: 01:30 to 03:30 on the clocks of Berlin is one hour.
    Instant start = local("2026-03-29T01:30");
    Instant stop = local("2026-03-29T03:30");

    SessionPrice price = tariff.price(start, stop, curve(start, 0, stop, 0));

    assertThat(price.lines())
        .extracting(CostLine::quantity, CostLine::amount)
        .containsExactly(Tuple.tuple(BigDecimal.ONE, euros(120)));
  }

  @Test
  void appliesABandTwiceWhenTheClockGoesBackAcrossIt() {
    Tariff tariff =
        tariff(
            element(band("00:00", "02:30"), time("1.00")),
            element(Restrictions.NONE, time("2.00")));
    // Last Sunday of October: from 01:30 summer time to 03:30 winter time is three hours, and
    // 02:00 to 02:30 happens twice. The cheap band applies 01:30-02:30 summer time and again
    // 02:00-02:30 winter time: 1.5 hours at each price.
    Instant start = Instant.parse("2026-10-24T23:30:00Z");
    Instant stop = Instant.parse("2026-10-25T02:30:00Z");

    SessionPrice price = tariff.price(start, stop, curve(start, 0, stop, 0));

    assertThat(price.lines())
        .extracting(CostLine::price, CostLine::quantity, CostLine::amount)
        .containsExactly(
            Tuple.tuple(new BigDecimal("1.00"), new BigDecimal("1.5"), euros(150)),
            Tuple.tuple(new BigDecimal("2.00"), new BigDecimal("1.5"), euros(300)));
    assertThat(price.total()).isEqualTo(euros(450));
  }

  @Test
  void billsASessionThatStopsWhenItStarts() {
    Tariff tariff = tariff(element(Restrictions.NONE, energy("0.39"), time("1.20"), flat("0.50")));
    Instant moment = Instant.parse("2026-11-30T10:00:00Z");

    SessionPrice price = tariff.price(moment, moment, curve(moment, 0, moment, 1000));

    assertThat(price.lines())
        .extracting(CostLine::type, CostLine::quantity, CostLine::amount)
        .containsExactly(tuple(ENERGY, "1", 39), tuple(FLAT, "1", 50));
  }

  @Test
  void appliesFromItsStartUntilItsEnd() {
    Instant from = Instant.parse("2026-12-01T00:00:00Z");
    Instant until = Instant.parse("2027-01-01T00:00:00Z");
    Tariff tariff =
        new Tariff(
            "WINTER",
            EUR,
            BERLIN,
            from,
            until,
            List.of(element(Restrictions.NONE, energy("0.39"))));

    assertThat(tariff.isValidAt(from.minusSeconds(1))).isFalse();
    assertThat(tariff.isValidAt(from)).isTrue();
    assertThat(tariff.isValidAt(until.minusSeconds(1))).isTrue();
    assertThat(tariff.isValidAt(until)).isFalse();
    assertThat(tariff(element(Restrictions.NONE, energy("0.39"))).isValidAt(Instant.MAX)).isTrue();
  }

  @Test
  void refusesATariffThatCannotPrice() {
    List<TariffElement> elements = List.of(element(Restrictions.NONE, energy("0.39")));
    Instant now = Instant.parse("2026-12-01T00:00:00Z");
    Currency yen = Currency.getInstance("JPY");

    assertThatThrownBy(() -> new Tariff("T", EUR, BERLIN, now, now, elements))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Tariff("T", EUR, BERLIN, now, null, List.of()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Tariff("T", yen, BERLIN, now, null, elements))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new TariffElement(List.of(), Restrictions.NONE))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> energy("-0.01")).isInstanceOf(IllegalArgumentException.class);
  }

  private static Tariff tariff(TariffElement... elements) {
    return new Tariff("T", EUR, BERLIN, Instant.EPOCH, null, List.of(elements));
  }

  private static TariffElement element(Restrictions restrictions, PriceComponent... components) {
    return new TariffElement(List.of(components), restrictions);
  }

  private static Restrictions band(String start, String end) {
    return new Restrictions(LocalTime.parse(start), LocalTime.parse(end), Set.of());
  }

  private static PriceComponent energy(String price) {
    return new PriceComponent(ENERGY, new BigDecimal(price));
  }

  private static PriceComponent time(String price) {
    return new PriceComponent(TIME, new BigDecimal(price));
  }

  private static PriceComponent flat(String price) {
    return new PriceComponent(FLAT, new BigDecimal(price));
  }

  private static EnergyCurve curve(Instant start, long meterStart, Instant stop, long meterStop) {
    return EnergyCurve.of(start, meterStart, List.of(), stop, meterStop);
  }

  private static Instant local(String dateTime) {
    return LocalDateTime.parse(dateTime).atZone(BERLIN).toInstant();
  }

  private static Money euros(long cents) {
    return new Money(cents, EUR);
  }

  private static Tuple tuple(PriceComponent.Type type, String quantity, long cents) {
    return Tuple.tuple(type, new BigDecimal(quantity), euros(cents));
  }
}
