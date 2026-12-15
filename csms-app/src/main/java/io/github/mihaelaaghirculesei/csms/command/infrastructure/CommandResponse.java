package io.github.mihaelaaghirculesei.csms.command.infrastructure;

import io.github.mihaelaaghirculesei.csms.command.domain.CommandStatus;
import io.github.mihaelaaghirculesei.csms.command.domain.CommandType;
import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommand;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * @param requestedBy the client that sent the command
 * @param answeredAt when the command reached its final status
 */
record CommandResponse(
    UUID id,
    CommandType type,
    String stationId,
    @Nullable Integer connectorId,
    @Nullable String idTag,
    CommandStatus status,
    String requestedBy,
    Instant requestedAt,
    @Nullable Instant answeredAt) {

  static CommandResponse of(RemoteCommand command, Instant now, Duration staleAfter) {
    return new CommandResponse(
        command.id(),
        command.type(),
        command.stationId(),
        command.connectorId(),
        command.idTag(),
        command.statusAt(now, staleAfter),
        command.requestedBy(),
        command.requestedAt(),
        command.answeredAt());
  }
}
