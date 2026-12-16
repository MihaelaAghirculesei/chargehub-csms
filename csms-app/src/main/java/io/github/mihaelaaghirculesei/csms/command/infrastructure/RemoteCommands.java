package io.github.mihaelaaghirculesei.csms.command.infrastructure;

import io.github.mihaelaaghirculesei.csms.command.domain.CommandStatus;
import io.github.mihaelaaghirculesei.csms.command.domain.CommandType;
import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommand;
import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommandRepository;
import io.github.mihaelaaghirculesei.csms.ocpp.ChargePointCalls;
import io.github.mihaelaaghirculesei.csms.ocpp.ChargePointNotConnectedException;
import io.github.mihaelaaghirculesei.csms.session.SessionSnapshot;
import io.github.mihaelaaghirculesei.ocpp.call.CallInProgressException;
import io.github.mihaelaaghirculesei.ocpp.frame.CallResult;
import io.github.mihaelaaghirculesei.ocpp.message.OcppMessages;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStartStopStatus;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStartTransactionRequest;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStartTransactionResponse;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStopTransactionRequest;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStopTransactionResponse;
import io.github.mihaelaaghirculesei.ocpp.payload.Action;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeoutException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ObjectNode;

/** Sends commands to charge points, and records how each one ends (docs/adr/0030). */
@Component
class RemoteCommands {

  private static final Logger log = LoggerFactory.getLogger(RemoteCommands.class);

  private final ChargePointCalls calls;
  private final RemoteCommandRepository commands;
  private final Executor executor;
  private final Clock clock;

  RemoteCommands(
      ChargePointCalls calls,
      RemoteCommandRepository commands,
      @Qualifier("applicationTaskExecutor") Executor executor,
      Clock clock) {
    this.calls = calls;
    this.commands = commands;
    this.executor = executor;
    this.clock = clock;
  }

  /**
   * Records a remote start and sends it; the answer of the charge point is recorded later.
   *
   * @throws ChargePointNotConnectedException if the station has no open connection
   * @throws CallInProgressException if the station is still answering another call
   */
  RemoteCommand remoteStart(
      String stationId, @Nullable Integer connectorId, String idTag, String requestedBy) {
    return send(
        RemoteCommand.remoteStart(
            UUID.randomUUID(), stationId, connectorId, idTag, requestedBy, clock.instant()),
        Action.REMOTE_START_TRANSACTION,
        OcppMessages.write(new RemoteStartTransactionRequest(connectorId, idTag)));
  }

  /**
   * Records a remote stop of an open session and sends it to the station that charges.
   *
   * @throws ChargePointNotConnectedException if the station has no open connection
   * @throws CallInProgressException if the station is still answering another call
   */
  RemoteCommand remoteStop(SessionSnapshot session, String requestedBy) {
    return send(
        RemoteCommand.remoteStop(
            UUID.randomUUID(),
            session.stationId(),
            session.connectorId(),
            session.transactionId(),
            requestedBy,
            clock.instant()),
        Action.REMOTE_STOP_TRANSACTION,
        OcppMessages.write(new RemoteStopTransactionRequest(session.transactionId())));
  }

  private RemoteCommand send(RemoteCommand command, Action action, ObjectNode payload) {
    // Stored before it is sent: an answer that came first would find no command to finish.
    commands.add(command);
    CompletableFuture<CallResult> answer;
    try {
      answer = calls.call(command.stationId(), action, payload);
    } catch (ChargePointNotConnectedException | CallInProgressException e) {
      // Kept as a failed attempt, so the record of who tried what stays whole.
      commands.finish(command.id(), CommandStatus.FAILED, clock.instant());
      throw e;
    }
    // Off the thread that completes the call, which reads the WebSocket or runs the timeouts.
    // Nothing waits on the returned stage: finish records every outcome and fails no further.
    var _ =
        answer.whenCompleteAsync((result, failure) -> finish(command, result, failure), executor);
    return command;
  }

  private void finish(
      RemoteCommand command, @Nullable CallResult result, @Nullable Throwable failure) {
    try {
      CommandStatus status = statusOf(command.type(), result, failure);
      if (!commands.finish(command.id(), status, clock.instant())) {
        log.warn("Command {} was already final, {} not recorded", command.id(), status);
      }
    } catch (RuntimeException e) {
      // Shown as timed out once stale: the client still learns it did not go through as asked.
      log.error("Recording the outcome of command {} failed", command.id(), e);
    }
  }

  private static CommandStatus statusOf(
      CommandType type, @Nullable CallResult result, @Nullable Throwable failure) {
    if (failure != null) {
      Throwable cause = failure instanceof CompletionException ? failure.getCause() : failure;
      return cause instanceof TimeoutException ? CommandStatus.TIMED_OUT : CommandStatus.FAILED;
    }
    ObjectNode payload = Objects.requireNonNull(result).payload();
    RemoteStartStopStatus status =
        switch (type) {
          case REMOTE_START ->
              OcppMessages.read(payload, RemoteStartTransactionResponse.class).status();
          case REMOTE_STOP ->
              OcppMessages.read(payload, RemoteStopTransactionResponse.class).status();
        };
    return status == RemoteStartStopStatus.ACCEPTED
        ? CommandStatus.ACCEPTED
        : CommandStatus.REJECTED;
  }
}
