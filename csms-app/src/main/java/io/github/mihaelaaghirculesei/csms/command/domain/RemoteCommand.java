package io.github.mihaelaaghirculesei.csms.command.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A command sent to a charge point through the API.
 *
 * @param connectorId the connector asked for; null lets the charge point choose
 * @param idTag the tag a remote start charges for
 * @param requestedBy the client of the access token that sent the command
 * @param answeredAt when the command reached its final status; null while pending
 */
public record RemoteCommand(
    UUID id,
    CommandType type,
    String stationId,
    @Nullable Integer connectorId,
    @Nullable String idTag,
    CommandStatus status,
    String requestedBy,
    Instant requestedAt,
    @Nullable Instant answeredAt) {

  public static RemoteCommand remoteStart(
      UUID id,
      String stationId,
      @Nullable Integer connectorId,
      String idTag,
      String requestedBy,
      Instant now) {
    return new RemoteCommand(
        id,
        CommandType.REMOTE_START,
        stationId,
        connectorId,
        idTag,
        CommandStatus.PENDING,
        requestedBy,
        now,
        null);
  }

  /**
   * The status to show. A command pending for longer than any answer can take lost its answer in a
   * restart of the central system: nothing will write its outcome any more.
   *
   * @param staleAfter longer than the call timeout of OCPP
   */
  public CommandStatus statusAt(Instant now, Duration staleAfter) {
    return status == CommandStatus.PENDING && !requestedAt.plus(staleAfter).isAfter(now)
        ? CommandStatus.TIMED_OUT
        : status;
  }
}
