package io.github.mihaelaaghirculesei.csms.command.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A command sent to a charge point through the API.
 *
 * @param connectorId the connector asked for, or the one a remote stop ends the charge on; null
 *     lets the charge point choose
 * @param idTag the tag a remote start charges for; null for a remote stop
 * @param transactionId the transaction a remote stop ends; null for a remote start
 * @param requestedBy the client of the access token that sent the command
 * @param answeredAt when the command reached its final status; null while pending
 */
public record RemoteCommand(
    UUID id,
    CommandType type,
    String stationId,
    @Nullable Integer connectorId,
    @Nullable String idTag,
    @Nullable Integer transactionId,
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
        null,
        CommandStatus.PENDING,
        requestedBy,
        now,
        null);
  }

  public static RemoteCommand remoteStop(
      UUID id,
      String stationId,
      int connectorId,
      int transactionId,
      String requestedBy,
      Instant now) {
    return new RemoteCommand(
        id,
        CommandType.REMOTE_STOP,
        stationId,
        connectorId,
        null,
        transactionId,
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
