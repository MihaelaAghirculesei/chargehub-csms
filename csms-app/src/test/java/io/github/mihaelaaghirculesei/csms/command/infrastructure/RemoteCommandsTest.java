package io.github.mihaelaaghirculesei.csms.command.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.github.mihaelaaghirculesei.csms.command.domain.CommandStatus;
import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommand;
import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommandRepository;
import io.github.mihaelaaghirculesei.csms.ocpp.ChargePointCalls;
import io.github.mihaelaaghirculesei.csms.ocpp.ChargePointNotConnectedException;
import io.github.mihaelaaghirculesei.csms.session.SessionSnapshot;
import io.github.mihaelaaghirculesei.ocpp.call.CallInProgressException;
import io.github.mihaelaaghirculesei.ocpp.call.PendingCalls;
import io.github.mihaelaaghirculesei.ocpp.frame.Call;
import io.github.mihaelaaghirculesei.ocpp.frame.CallError;
import io.github.mihaelaaghirculesei.ocpp.frame.CallResult;
import io.github.mihaelaaghirculesei.ocpp.frame.ErrorCode;
import io.github.mihaelaaghirculesei.ocpp.message.OcppMessages;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStartStopStatus;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStartTransactionResponse;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStopTransactionResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * How each way a call can end is recorded, with the real bookkeeping of calls in flight but without
 * a connection or a database.
 */
class RemoteCommandsTest {

  private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");
  private static final String STATION = "CP-1";

  private final InMemoryCommands commands = new InMemoryCommands();
  private PendingCalls pendingCalls = new PendingCalls(Duration.ofMinutes(1));
  private @Nullable Call sent;
  private boolean connected = true;

  private final ChargePointCalls calls =
      (stationId, action, payload) -> {
        if (!connected) {
          throw new ChargePointNotConnectedException(stationId);
        }
        Call call = new Call(UUID.randomUUID().toString(), action.wireName(), payload);
        sent = call;
        return pendingCalls.begin(stationId, call);
      };

  private final RemoteCommands remoteCommands =
      new RemoteCommands(calls, commands, Runnable::run, Clock.fixed(NOW, ZoneOffset.UTC));

  @Test
  void sendsTheTagAndConnectorAndRecordsTheCommandAsPending() {
    RemoteCommand command = remoteCommands.remoteStart(STATION, 2, "TAG-1", "demo");

    assertThat(sentCall().action()).isEqualTo("RemoteStartTransaction");
    assertThat(sentCall().payload().path("idTag").stringValue()).isEqualTo("TAG-1");
    assertThat(sentCall().payload().path("connectorId").intValue()).isEqualTo(2);
    assertThat(commands.statusOf(command)).isEqualTo(CommandStatus.PENDING);
  }

  @Test
  void recordsAnAcceptedCommand() {
    RemoteCommand command = remoteCommands.remoteStart(STATION, null, "TAG-1", "demo");

    answer(RemoteStartStopStatus.ACCEPTED);

    assertThat(commands.statusOf(command)).isEqualTo(CommandStatus.ACCEPTED);
    assertThat(commands.find(command.id()).orElseThrow().answeredAt()).isEqualTo(NOW);
  }

  @Test
  void recordsARejectedCommand() {
    RemoteCommand command = remoteCommands.remoteStart(STATION, null, "TAG-1", "demo");

    answer(RemoteStartStopStatus.REJECTED);

    assertThat(commands.statusOf(command)).isEqualTo(CommandStatus.REJECTED);
  }

  @Test
  void recordsAnErrorOfTheStationAsFailed() {
    RemoteCommand command = remoteCommands.remoteStart(STATION, null, "TAG-1", "demo");

    pendingCalls.answer(
        STATION,
        new CallError(
            sentCall().messageId(),
            ErrorCode.INTERNAL_ERROR,
            "",
            JsonNodeFactory.instance.objectNode()));

    assertThat(commands.statusOf(command)).isEqualTo(CommandStatus.FAILED);
  }

  @Test
  void recordsALostConnectionAsFailed() {
    RemoteCommand command = remoteCommands.remoteStart(STATION, null, "TAG-1", "demo");

    pendingCalls.connectionClosed(STATION);

    assertThat(commands.statusOf(command)).isEqualTo(CommandStatus.FAILED);
  }

  @Test
  void recordsNoAnswerInTimeAsTimedOut() {
    pendingCalls = new PendingCalls(Duration.ofMillis(50));
    RemoteCommand command = remoteCommands.remoteStart(STATION, null, "TAG-1", "demo");

    await()
        .atMost(Duration.ofSeconds(5))
        .until(() -> commands.statusOf(command) == CommandStatus.TIMED_OUT);
  }

  @Test
  void recordsACommandForAStationThatIsNotConnectedAsFailed() {
    connected = false;

    assertThatThrownBy(() -> remoteCommands.remoteStart(STATION, null, "TAG-1", "demo"))
        .isInstanceOf(ChargePointNotConnectedException.class);
    assertThat(commands.stored.values())
        .singleElement()
        .extracting(RemoteCommand::status)
        .isEqualTo(CommandStatus.FAILED);
  }

  @Test
  void recordsACommandForABusyStationAsFailed() {
    RemoteCommand first = remoteCommands.remoteStart(STATION, null, "TAG-1", "demo");

    assertThatThrownBy(() -> remoteCommands.remoteStart(STATION, null, "TAG-2", "demo"))
        .isInstanceOf(CallInProgressException.class);
    assertThat(commands.stored.values())
        .filteredOn(command -> !command.id().equals(first.id()))
        .singleElement()
        .extracting(RemoteCommand::status)
        .isEqualTo(CommandStatus.FAILED);
    assertThat(commands.statusOf(first)).isEqualTo(CommandStatus.PENDING);
  }

  @Test
  void sendsTheTransactionOfARemoteStopAndRecordsWhereItCharges() {
    RemoteCommand command =
        remoteCommands.remoteStop(new SessionSnapshot(42, STATION, 2, true), "demo");

    assertThat(sentCall().action()).isEqualTo("RemoteStopTransaction");
    assertThat(sentCall().payload().path("transactionId").intValue()).isEqualTo(42);
    assertThat(command.stationId()).isEqualTo(STATION);
    assertThat(command.connectorId()).isEqualTo(2);
    assertThat(commands.statusOf(command)).isEqualTo(CommandStatus.PENDING);
  }

  @Test
  void recordsARejectedRemoteStop() {
    RemoteCommand command =
        remoteCommands.remoteStop(new SessionSnapshot(42, STATION, 1, true), "demo");

    pendingCalls.answer(
        STATION,
        new CallResult(
            sentCall().messageId(),
            OcppMessages.write(new RemoteStopTransactionResponse(RemoteStartStopStatus.REJECTED))));

    assertThat(commands.statusOf(command)).isEqualTo(CommandStatus.REJECTED);
  }

  private void answer(RemoteStartStopStatus status) {
    pendingCalls.answer(
        STATION,
        new CallResult(
            sentCall().messageId(),
            OcppMessages.write(new RemoteStartTransactionResponse(status))));
  }

  private Call sentCall() {
    assertThat(sent).isNotNull();
    return sent;
  }

  private static final class InMemoryCommands implements RemoteCommandRepository {

    private final Map<UUID, RemoteCommand> stored = new HashMap<>();

    @Override
    public synchronized void add(RemoteCommand command) {
      stored.put(command.id(), command);
    }

    @Override
    public synchronized Optional<RemoteCommand> find(UUID id) {
      return Optional.ofNullable(stored.get(id));
    }

    @Override
    public synchronized boolean finish(UUID id, CommandStatus status, Instant answeredAt) {
      RemoteCommand command = stored.get(id);
      if (command == null || command.status() != CommandStatus.PENDING) {
        return false;
      }
      stored.put(
          id,
          new RemoteCommand(
              id,
              command.type(),
              command.stationId(),
              command.connectorId(),
              command.idTag(),
              command.transactionId(),
              status,
              command.requestedBy(),
              command.requestedAt(),
              answeredAt));
      return true;
    }

    synchronized CommandStatus statusOf(RemoteCommand command) {
      return find(command.id()).orElseThrow().status();
    }
  }
}
