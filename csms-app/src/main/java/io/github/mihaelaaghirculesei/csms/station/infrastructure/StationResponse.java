package io.github.mihaelaaghirculesei.csms.station.infrastructure;

import io.github.mihaelaaghirculesei.csms.station.domain.ChargingStation;
import io.github.mihaelaaghirculesei.csms.station.domain.Connector;
import io.github.mihaelaaghirculesei.csms.station.domain.ConnectorError;
import io.github.mihaelaaghirculesei.csms.station.domain.ConnectorErrorCode;
import io.github.mihaelaaghirculesei.csms.station.domain.ConnectorStatus;
import io.github.mihaelaaghirculesei.csms.station.domain.StationDetails;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** A charging station with the last status of each of its connectors. */
public record StationResponse(
    String id,
    String vendor,
    String model,
    @Nullable String serialNumber,
    @Nullable String firmwareVersion,
    boolean online,
    Instant lastBootAt,
    Instant lastSeenAt,
    List<ConnectorResponse> connectors) {

  static StationResponse of(ChargingStation station) {
    StationDetails details = station.details();
    return new StationResponse(
        station.id(),
        details.vendor(),
        details.model(),
        details.serialNumber(),
        details.firmwareVersion(),
        station.online(),
        station.lastBootAt(),
        station.lastSeenAt(),
        station.connectors().stream()
            .sorted(Comparator.comparingInt(Connector::id))
            .map(ConnectorResponse::of)
            .toList());
  }

  /** The last status a station reported for one of its connectors. */
  public record ConnectorResponse(
      @Schema(description = "0 for the whole station, from 1 for each connector") int id,
      ConnectorStatus status,
      @Schema(description = "What the station reported as wrong; null when nothing")
          @Nullable ConnectorErrorResponse error,
      @Schema(description = "When the station says the status was reached") Instant reportedAt) {

    static ConnectorResponse of(Connector connector) {
      ConnectorError error = connector.error();
      return new ConnectorResponse(
          connector.id(),
          connector.status(),
          error.code() == ConnectorErrorCode.NO_ERROR
              ? null
              : new ConnectorErrorResponse(error.code(), error.info(), error.vendorErrorCode()),
          connector.reportedAt());
    }
  }

  /** What a station reported as wrong with a connector. */
  public record ConnectorErrorResponse(
      ConnectorErrorCode code, @Nullable String info, @Nullable String vendorErrorCode) {}
}
