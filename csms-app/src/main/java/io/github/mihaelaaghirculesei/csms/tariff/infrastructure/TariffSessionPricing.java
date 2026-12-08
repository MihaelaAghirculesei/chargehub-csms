package io.github.mihaelaaghirculesei.csms.tariff.infrastructure;

import io.github.mihaelaaghirculesei.csms.tariff.ChargedSession;
import io.github.mihaelaaghirculesei.csms.tariff.PricedSession;
import io.github.mihaelaaghirculesei.csms.tariff.SessionPricing;
import io.github.mihaelaaghirculesei.csms.tariff.domain.CostLine;
import io.github.mihaelaaghirculesei.csms.tariff.domain.EnergyCurve;
import io.github.mihaelaaghirculesei.csms.tariff.domain.SessionPrice;
import io.github.mihaelaaghirculesei.csms.tariff.domain.Tariff;
import io.github.mihaelaaghirculesei.csms.tariff.domain.TariffRepository;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Prices a session with the tariff in force at its start, for the whole session: a tariff that
 * changes while a car charges applies from the next session, as the driver saw it when starting.
 */
@Component
class TariffSessionPricing implements SessionPricing {

  private final TariffRepository tariffs;

  TariffSessionPricing(TariffRepository tariffs) {
    this.tariffs = tariffs;
  }

  @Override
  public Optional<PricedSession> price(ChargedSession session) {
    return tariffs
        .findInForce(session.stationId(), session.startedAt())
        .map(tariff -> priced(tariff, session));
  }

  private static PricedSession priced(Tariff tariff, ChargedSession session) {
    EnergyCurve curve =
        EnergyCurve.of(
            session.startedAt(),
            session.meterStart(),
            session.readings().stream()
                .map(reading -> new EnergyCurve.Reading(reading.sampledAt(), reading.wattHours()))
                .toList(),
            session.stoppedAt(),
            session.meterStop());
    SessionPrice price = tariff.price(session.startedAt(), session.stoppedAt(), curve);
    return new PricedSession(
        tariff.id(),
        price.lines().stream().map(TariffSessionPricing::line).toList(),
        price.total());
  }

  private static PricedSession.Line line(CostLine line) {
    PricedSession.Type type =
        switch (line.type()) {
          case ENERGY -> PricedSession.Type.ENERGY;
          case TIME -> PricedSession.Type.TIME;
          case FLAT -> PricedSession.Type.FLAT;
        };
    return new PricedSession.Line(type, line.price(), line.quantity(), line.amount());
  }
}
