package io.github.mihaelaaghirculesei.simulator.chargepoint;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mihaelaaghirculesei.ocpp.message.AuthorizationStatus;
import io.github.mihaelaaghirculesei.ocpp.message.IdTagInfo;
import io.github.mihaelaaghirculesei.ocpp.message.MeterValue;
import io.github.mihaelaaghirculesei.ocpp.message.MeterValuesRequest;
import io.github.mihaelaaghirculesei.ocpp.message.Reason;
import io.github.mihaelaaghirculesei.ocpp.message.SampledValue;
import io.github.mihaelaaghirculesei.ocpp.message.StartTransactionRequest;
import io.github.mihaelaaghirculesei.ocpp.message.StartTransactionResponse;
import io.github.mihaelaaghirculesei.ocpp.message.StopTransactionRequest;
import io.github.mihaelaaghirculesei.ocpp.message.StopTransactionResponse;
import io.github.mihaelaaghirculesei.ocpp.payload.Action;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;

class TransactionQueueTest {

  private static final Instant NOW = Instant.parse("2026-11-30T08:00:00Z");

  private final TransactionQueue queue = new TransactionQueue();
  private final FakeSender sender = new FakeSender();

  @Test
  void givesEachOfflineTransactionItsOwnProvisionalIdBelowZero() {
    int first = queue.start(start(1));
    int second = queue.start(start(2));

    assertThat(first).isNegative();
    assertThat(second).isNegative().isNotEqualTo(first);
  }

  @Test
  void sendsTheMessagesInTheOrderTheyHappened() throws InterruptedException {
    int transaction = queue.start(start(1));
    queue.add(Action.METER_VALUES, readings(transaction));
    queue.add(Action.STOP_TRANSACTION, stop(transaction));

    queue.sendAll(sender);

    assertThat(sender.sent)
        .extracting(Object::getClass)
        .containsExactly(
            StartTransactionRequest.class, MeterValuesRequest.class, StopTransactionRequest.class);
    assertThat(queue.isEmpty()).isTrue();
  }

  @Test
  void givesTheLaterMessagesTheIdTheCentralSystemGaveTheStart() throws InterruptedException {
    sender.nextTransactionId = 41;
    int first = queue.start(start(1));
    queue.add(Action.STOP_TRANSACTION, stop(first));
    int second = queue.start(start(2));
    queue.add(Action.METER_VALUES, readings(second));
    queue.add(Action.STOP_TRANSACTION, stop(second));

    queue.sendAll(sender);

    assertThat(sender.sent)
        .filteredOn(StopTransactionRequest.class::isInstance)
        .extracting(request -> ((StopTransactionRequest) request).transactionId())
        .containsExactly(41, 42);
    assertThat(sender.sent)
        .filteredOn(MeterValuesRequest.class::isInstance)
        .extracting(request -> ((MeterValuesRequest) request).transactionId())
        .containsExactly(42);
  }

  @Test
  void givesALiveMessageOfASessionStartedOfflineItsRealId() throws InterruptedException {
    sender.nextTransactionId = 7;
    int transaction = queue.start(start(1));
    queue.sendAll(sender);

    Object stop = queue.withRealId(stop(transaction));

    assertThat(((StopTransactionRequest) stop).transactionId()).isEqualTo(7);
  }

  @Test
  void leavesAMessageWithARealIdAsItIs() {
    StopTransactionRequest stop = stop(3);

    assertThat(queue.withRealId(stop)).isSameAs(stop);
  }

  @Test
  void keepsAMessageThatFailedFirstInTheQueue() throws InterruptedException {
    int transaction = queue.start(start(1));
    queue.add(Action.STOP_TRANSACTION, stop(transaction));
    sender.failOn = Action.STOP_TRANSACTION;

    assertThatThrownBy(() -> queue.sendAll(sender)).isInstanceOf(SessionFailedException.class);
    sender.failOn = null;
    queue.sendAll(sender);

    assertThat(sender.sent)
        .extracting(Object::getClass)
        .containsExactly(StartTransactionRequest.class, StopTransactionRequest.class);
    assertThat(((StopTransactionRequest) sender.sent.getLast()).transactionId()).isEqualTo(1);
  }

  @Test
  void acceptsOnlyMessagesOfAStartedTransaction() {
    StartTransactionRequest start = start(1);

    assertThatThrownBy(() -> queue.add(Action.START_TRANSACTION, start))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static StartTransactionRequest start(int connectorId) {
    return new StartTransactionRequest(connectorId, "SIM-TAG", 0, null, NOW);
  }

  private static MeterValuesRequest readings(int transactionId) {
    return new MeterValuesRequest(
        1,
        transactionId,
        List.of(
            new MeterValue(
                NOW,
                List.of(
                    new SampledValue(
                        "100",
                        "Sample.Periodic",
                        null,
                        "Energy.Active.Import.Register",
                        null,
                        null,
                        "Wh")))));
  }

  private static StopTransactionRequest stop(int transactionId) {
    return new StopTransactionRequest("SIM-TAG", 100, NOW, transactionId, Reason.LOCAL, null);
  }

  /** Answers like a central system that numbers transactions, and records what it got. */
  private static final class FakeSender implements TransactionQueue.Sender {

    private final List<Object> sent = new ArrayList<>();
    private int nextTransactionId = 1;
    private Action failOn;

    @Override
    public Object send(Action action, Object request) {
      if (action == failOn) {
        throw new SessionFailedException(action + " failed", null);
      }
      sent.add(request);
      IdTagInfo accepted = new IdTagInfo(AuthorizationStatus.ACCEPTED, null, null);
      return switch (request) {
        case StartTransactionRequest ignored ->
            new StartTransactionResponse(accepted, nextTransactionId++);
        case StopTransactionRequest ignored -> new StopTransactionResponse(accepted);
        default -> JsonNodeFactory.instance.objectNode();
      };
    }
  }
}
