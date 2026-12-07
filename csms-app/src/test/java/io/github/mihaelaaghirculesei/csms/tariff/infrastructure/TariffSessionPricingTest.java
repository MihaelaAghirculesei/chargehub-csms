package io.github.mihaelaaghirculesei.csms.tariff.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mihaelaaghirculesei.csms.shared.Money;
import io.github.mihaelaaghirculesei.csms.tariff.ChargedSession;
import io.github.mihaelaaghirculesei.csms.tariff.PricedSession;
import io.github.mihaelaaghirculesei.csms.tariff.PricedSession.Line;
import io.github.mihaelaaghirculesei.csms.tariff.domain.PriceComponent;
import io.github.mihaelaaghirculesei.csms.tariff.domain.Restrictions;
import io.github.mihaelaaghirculesei.csms.tariff.domain.Tariff;
import io.github.mihaelaaghirculesei.csms.tariff.domain.TariffElement;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TariffSessionPricingTest {

  private static final Currency EUR = Currency.getInstance("EUR");
  private static final Instant START = Instant.parse("2026-11-30T20:00:00Z");
  private static final Instant STOP = Instant.parse("2026-11-30T22:00:00Z");

  // Day energy until 22:00 in Berlin, night energy after it, and a fee per session.
  private static final Tariff DAY_AND_NIGHT =
      new Tariff(
          "DAY-NIGHT",
          EUR,
          ZoneId.of("Europe/Berlin"),
          Instant.parse("2026-01-01T00:00:00Z"),
          null,
          List.of(
              new TariffElement(
                  List.of(price(PriceComponent.Type.ENERGY, "0.39")),
                  new Restrictions(LocalTime.of(6, 0), LocalTime.of(22, 0), Set.of())),
              new TariffElement(
                  List.of(
                      price(PriceComponent.Type.ENERGY, "0.29"),
                      price(PriceComponent.Type.FLAT, "1.00")),
                  Restrictions.NONE)));

  @Test
  void pricesASessionWithTheTariffInForceForItsStationAtItsStart() {
    List<String> asked = new ArrayList<>();
    TariffSessionPricing pricing =
        new TariffSessionPricing((stationId, moment) -> {
          asked.add(stationId + " " + moment);
          return Optional.of(DAY_AND_NIGHT);
        });
    // 15 kWh before 22:00 in Berlin and 5 kWh after it; the readings come in any order.
    ChargedSession session =
        new ChargedSession(
            "CP-1",
            START,
            1_000,
            STOP,
            21_000,
            List.of(
                new ChargedSession.Reading(Instant.parse("2026-11-30T21:00:00Z"), 16_000),
                new ChargedSession.Reading(Instant.parse("2026-11-30T20:30:00Z"), 9_000)));

    Optional<PricedSession> priced = pricing.price(session);

    assertThat(asked).containsExactly("CP-1 " + START);
    assertThat(priced)
        .contains(
            new PricedSession(
                "DAY-NIGHT",
                List.of(energy("0.39", "15", 585), energy("0.29", "5", 145), flat(100)),
                euros(830)));
  }

  @Test
  void pricesNothingWhenNoTariffIsInForce() {
    TariffSessionPricing pricing =
        new TariffSessionPricing((stationId, moment) -> Optional.empty());

    assertThat(pricing.price(new ChargedSession("CP-1", START, 0, STOP, 20_000, List.of())))
        .isEmpty();
  }

  @Test
  void chargesOnlyTheFeeForASessionThatDeliveredNoEnergy() {
    TariffSessionPricing pricing =
        new TariffSessionPricing((stationId, moment) -> Optional.of(DAY_AND_NIGHT));

    assertThat(pricing.price(new ChargedSession("CP-1", START, 500, STOP, 500, List.of())))
        .map(PricedSession::lines)
        .contains(List.of(flat(100)));
  }

  private static Line energy(String price, String kilowattHours, long cents) {
    return new Line(
        PricedSession.Type.ENERGY,
        new BigDecimal(price),
        new BigDecimal(kilowattHours),
        euros(cents));
  }

  private static Line flat(long cents) {
    return new Line(PricedSession.Type.FLAT, new BigDecimal("1.00"), BigDecimal.ONE, euros(cents));
  }

  private static PriceComponent price(PriceComponent.Type type, String price) {
    return new PriceComponent(type, new BigDecimal(price));
  }

  private static Money euros(long cents) {
    return new Money(cents, EUR);
  }
}
