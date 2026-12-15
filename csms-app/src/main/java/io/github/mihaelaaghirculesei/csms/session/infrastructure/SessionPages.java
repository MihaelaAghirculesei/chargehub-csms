package io.github.mihaelaaghirculesei.csms.session.infrastructure;

import io.github.mihaelaaghirculesei.csms.web.PageQuery;
import java.time.OffsetDateTime;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Reads pages of sessions for the API, newest first, see docs/adr/0028. Transaction ids come from a
 * sequence, so the highest id is the latest session the central system received.
 */
@Component
class SessionPages {

  private final JdbcClient jdbc;

  SessionPages(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  List<SessionSummaryResponse> find(
      PageQuery query, @Nullable String stationId, @Nullable SessionState state) {
    Integer before = query.afterAsInt();
    JdbcClient.StatementSpec statement =
        jdbc.sql(sql(before != null, stationId != null, state))
            .param("limit", query.fetchLimit().max());
    if (before != null) {
      statement = statement.param("before", before);
    }
    if (stationId != null) {
      statement = statement.param("stationId", stationId);
    }
    return statement
        .query((row, rowNumber) -> {
          OffsetDateTime stoppedAt = row.getObject("stopped_at", OffsetDateTime.class);
          return new SessionSummaryResponse(
              row.getInt("transaction_id"),
              row.getString("station_id"),
              row.getInt("connector_id"),
              row.getString("id_tag"),
              stoppedAt == null ? SessionState.ACTIVE : SessionState.COMPLETED,
              row.getObject("started_at", OffsetDateTime.class).toInstant(),
              stoppedAt == null ? null : stoppedAt.toInstant());
        })
        .list();
  }

  /**
   * The statement for the conditions asked for, and only those: a condition such as "(? is null or
   * station_id = ?)" would keep PostgreSQL from using the index of the station.
   */
  static String sql(boolean before, boolean station, @Nullable SessionState state) {
    StringBuilder sql =
        new StringBuilder(
            """
            select transaction_id, station_id, connector_id, id_tag, started_at, stopped_at
            from charging_session
            where true\
            """);
    if (before) {
      sql.append(" and transaction_id < :before");
    }
    if (station) {
      sql.append(" and station_id = :stationId");
    }
    if (state != null) {
      sql.append(
          state == SessionState.ACTIVE ? " and stopped_at is null" : " and stopped_at is not null");
    }
    return sql.append(" order by transaction_id desc limit :limit").toString();
  }
}
