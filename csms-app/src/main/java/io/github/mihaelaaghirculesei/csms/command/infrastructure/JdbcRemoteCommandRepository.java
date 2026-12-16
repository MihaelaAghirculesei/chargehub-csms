package io.github.mihaelaaghirculesei.csms.command.infrastructure;

import io.github.mihaelaaghirculesei.csms.command.domain.CommandStatus;
import io.github.mihaelaaghirculesei.csms.command.domain.CommandType;
import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommand;
import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommandRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcRemoteCommandRepository implements RemoteCommandRepository {

  private static final String INSERT =
      """
      insert into remote_command
          (id, type, station_id, connector_id, id_tag, transaction_id, status, requested_by,
           requested_at)
      values (:id, :type, :stationId, :connectorId, :idTag, :transactionId, :status, :requestedBy,
              :requestedAt)
      """;

  // The condition on the status makes the move a compare and set (see the repository contract).
  private static final String FINISH =
      """
      update remote_command set status = ?, answered_at = ?
      where id = ? and status = 'PENDING'
      """;

  private static final String FIND =
      """
      select id, type, station_id, connector_id, id_tag, transaction_id, status, requested_by,
             requested_at, answered_at
      from remote_command where id = ?
      """;

  private final JdbcClient jdbc;

  JdbcRemoteCommandRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void add(RemoteCommand command) {
    jdbc.sql(INSERT)
        .param("id", command.id())
        .param("type", command.type().name())
        .param("stationId", command.stationId())
        .param("connectorId", command.connectorId())
        .param("idTag", command.idTag())
        .param("transactionId", command.transactionId())
        .param("status", command.status().name())
        .param("requestedBy", command.requestedBy())
        .param("requestedAt", command.requestedAt().atOffset(ZoneOffset.UTC))
        .update();
  }

  @Override
  public Optional<RemoteCommand> find(UUID id) {
    return jdbc.sql(FIND).param(id).query((row, number) -> command(row)).optional();
  }

  @Override
  public boolean finish(UUID id, CommandStatus status, Instant answeredAt) {
    return jdbc.sql(FINISH).params(status.name(), answeredAt.atOffset(ZoneOffset.UTC), id).update()
        == 1;
  }

  private static RemoteCommand command(ResultSet row) throws SQLException {
    @Nullable OffsetDateTime answeredAt = row.getObject("answered_at", OffsetDateTime.class);
    return new RemoteCommand(
        row.getObject("id", UUID.class),
        CommandType.valueOf(row.getString("type")),
        row.getString("station_id"),
        row.getObject("connector_id", Integer.class),
        row.getString("id_tag"),
        row.getObject("transaction_id", Integer.class),
        CommandStatus.valueOf(row.getString("status")),
        row.getString("requested_by"),
        row.getObject("requested_at", OffsetDateTime.class).toInstant(),
        answeredAt == null ? null : answeredAt.toInstant());
  }
}
