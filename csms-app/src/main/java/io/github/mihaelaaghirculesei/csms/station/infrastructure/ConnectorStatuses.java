package io.github.mihaelaaghirculesei.csms.station.infrastructure;

import io.github.mihaelaaghirculesei.csms.station.domain.ConnectorErrorCode;
import io.github.mihaelaaghirculesei.csms.station.domain.ConnectorStatus;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The current status of every connector, read in one query for a new subscriber. */
@Component
class ConnectorStatuses {

  private static final String ALL =
      """
      select charging_station_id, connector_id, status, error_code, reported_at
      from connector
      order by charging_station_id, connector_id
      """;

  private final JdbcClient jdbc;

  ConnectorStatuses(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  List<ConnectorStatusEvent> all() {
    return jdbc.sql(ALL)
        .query((row, number) ->
            new ConnectorStatusEvent(
                row.getString("charging_station_id"),
                row.getInt("connector_id"),
                ConnectorStatus.valueOf(row.getString("status")),
                ConnectorStatusEvent.errorOrNull(
                    ConnectorErrorCode.valueOf(row.getString("error_code"))),
                row.getObject("reported_at", OffsetDateTime.class).toInstant()))
        .list();
  }
}
