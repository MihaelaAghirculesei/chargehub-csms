package io.github.mihaelaaghirculesei.csms.session.infrastructure;

import io.github.mihaelaaghirculesei.csms.session.StopReason;
import io.github.mihaelaaghirculesei.csms.session.domain.EnergyUsed;
import io.github.mihaelaaghirculesei.csms.session.domain.Session;
import io.github.mihaelaaghirculesei.csms.session.domain.SessionStart;
import io.github.mihaelaaghirculesei.csms.session.domain.SessionStop;
import io.github.mihaelaaghirculesei.csms.session.domain.TagStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** A charging session with its stop, if any, and the energy it has used. */
public record SessionResponse(
    int id,
    String stationId,
    int connectorId,
    String idTag,
    @Schema(description = "What the central system answered to the tag that started the session")
        TagStatus tagStatus,
    SessionState state,
    @Schema(description = "By the clock of the charging station") Instant startedAt,
    @Schema(description = "The energy register at the start, in Wh") long meterStartWh,
    @Schema(description = "Null while the session is active") @Nullable StopResponse stop,
    EnergyUsedResponse energyUsed,
    @Schema(description = "Whether a time of the station was far from the time it was received")
        boolean clockGapFlagged) {

  static SessionResponse of(Session session, EnergyUsed energyUsed) {
    SessionStart start = session.start();
    SessionStop stop = session.stop();
    return new SessionResponse(
        session.transactionId(),
        start.stationId(),
        start.connectorId(),
        start.idTag(),
        session.tagStatus(),
        session.isOpen() ? SessionState.ACTIVE : SessionState.COMPLETED,
        start.startedAt(),
        start.meterStart(),
        stop == null
            ? null
            : new StopResponse(stop.stoppedAt(), stop.meterStop(), stop.reason(), stop.idTag()),
        new EnergyUsedResponse(energyUsed.energy().wattHours(), energyUsed.measuredAt()),
        session.clockGapFlagged());
  }

  /** How a session stopped. */
  public record StopResponse(
      @Schema(description = "By the clock of the charging station") Instant stoppedAt,
      @Schema(description = "The energy register at the stop, in Wh") long meterStopWh,
      StopReason reason,
      @Schema(description = "The tag that stopped the session, when a driver presented one")
          @Nullable String idTag) {}

  /** The energy a session has used, none when its register went down. */
  public record EnergyUsedResponse(
      long wattHours,
      @Schema(
              description =
                  "When the register was read: the stop, the latest reading, or the start")
          Instant measuredAt) {}
}
