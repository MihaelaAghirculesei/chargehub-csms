package io.github.mihaelaaghirculesei.csms.tariff.domain;

import java.time.Instant;
import java.util.Optional;

/** Where the tariffs of the central system are kept. */
public interface TariffRepository {

  /**
   * The tariff in force at a moment for a station: its own one if it has one then, otherwise the
   * default one. Empty when neither is in force.
   */
  Optional<Tariff> findInForce(String stationId, Instant moment);
}
