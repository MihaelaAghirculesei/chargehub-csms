package io.github.mihaelaaghirculesei.csms.command.infrastructure;

import io.github.mihaelaaghirculesei.csms.command.domain.CommandStatus;
import io.github.mihaelaaghirculesei.csms.command.domain.CommandType;
import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * @param transactionId the transaction a remote stop ends
 * @param requestedBy the client that sent the command, or system:payment for the stop of a session
 *     whose card was declined
 * @param answeredAt when the command reached its final status
 */
record CommandResponse(
    UUID id,
    @Schema(
            description =
                "More types will come with new commands: a client skips a type it does not know.")
        CommandType type,
    String stationId,
    @Nullable Integer connectorId,
    @Nullable String idTag,
    @Nullable Integer transactionId,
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
        command.transactionId(),
        command.statusAt(now, staleAfter),
        command.requestedBy(),
        command.requestedAt(),
        command.answeredAt());
  }
}
