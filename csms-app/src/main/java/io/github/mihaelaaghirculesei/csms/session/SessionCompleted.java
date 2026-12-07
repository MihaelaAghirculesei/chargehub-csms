package io.github.mihaelaaghirculesei.csms.session;

import java.time.Instant;
import java.util.List;

/**
 * A charge point stopped a session and the central system stored the stop.
 *
 * @param idTag the tag that started the session
 * @param authorized whether the tag was accepted at start
 * @param meterStart the energy register at start in Wh
 * @param meterStop the energy register at stop in Wh
 * @param readings the energy register between start and stop, by station time, as stored when the
 *     stop was handled. A reading that arrives later is not added: the event is a fact about the
 *     stop and does not change, so whoever needs such a reading reads it in its own time.
 */
public record SessionCompleted(
    int transactionId,
    String stationId,
    int connectorId,
    String idTag,
    boolean authorized,
    long meterStart,
    long meterStop,
    Instant startedAt,
    Instant stoppedAt,
    StopReason reason,
    List<RegisterReading> readings) {

  public SessionCompleted {
    readings = List.copyOf(readings);
  }
}
