package io.github.mihaelaaghirculesei.csms.station.infrastructure;

import io.github.mihaelaaghirculesei.csms.station.domain.ConnectorErrorCode;
import io.github.mihaelaaghirculesei.csms.station.domain.ConnectorStatus;
import io.github.mihaelaaghirculesei.csms.station.domain.ConnectorStatusChanged;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** The whole status of one connector, as one event of the stream. */
record ConnectorStatusEvent(
    String stationId,
    @Schema(description = "0 for the whole station, from 1 for each connector") int connectorId,
    ConnectorStatus status,
    @Schema(description = "What the station reported as wrong; null when nothing")
        @Nullable ConnectorErrorCode errorCode,
    @Schema(description = "When the station says the status was reached") Instant reportedAt) {

  static final String NAME = "connector-status";

  static ConnectorStatusEvent of(ConnectorStatusChanged change) {
    return new ConnectorStatusEvent(
        change.stationId(),
        change.connectorId(),
        change.current(),
        errorOrNull(change.errorCode()),
        change.changedAt());
  }

  static @Nullable ConnectorErrorCode errorOrNull(ConnectorErrorCode code) {
    return code == ConnectorErrorCode.NO_ERROR ? null : code;
  }
}
