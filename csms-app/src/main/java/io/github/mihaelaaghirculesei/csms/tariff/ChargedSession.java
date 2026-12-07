package io.github.mihaelaaghirculesei.csms.tariff;

import java.time.Instant;
import java.util.List;

/**
 * What a session delivered, as much as pricing needs to know.
 *
 * @param meterStart the energy register at start in Wh
 * @param meterStop the energy register at stop in Wh
 * @param readings the energy register in between, in any order; they split the energy where the
 *     price changes during the session
 */
public record ChargedSession(
    String stationId,
    Instant startedAt,
    long meterStart,
    Instant stoppedAt,
    long meterStop,
    List<Reading> readings) {

  public ChargedSession {
    readings = List.copyOf(readings);
  }

  /** A reading of the energy register in Wh, by the clock of the station. */
  public record Reading(Instant sampledAt, long wattHours) {}
}
