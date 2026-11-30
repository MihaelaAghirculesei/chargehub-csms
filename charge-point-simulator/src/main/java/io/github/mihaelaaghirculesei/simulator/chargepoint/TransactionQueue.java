package io.github.mihaelaaghirculesei.simulator.chargepoint;

import io.github.mihaelaaghirculesei.ocpp.message.MeterValuesRequest;
import io.github.mihaelaaghirculesei.ocpp.message.StartTransactionRequest;
import io.github.mihaelaaghirculesei.ocpp.message.StartTransactionResponse;
import io.github.mihaelaaghirculesei.ocpp.message.StopTransactionRequest;
import io.github.mihaelaaghirculesei.ocpp.payload.Action;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * The transaction messages a charge point could not send while it was offline, in the order they
 * happened. OCPP 1.6 asks a charge point to keep them and to send them, in that order, once it is
 * connected again. Not thread-safe.
 *
 * <p>A transaction started offline has no id yet: the central system gives it in the answer to the
 * start. Until then it has a provisional id below zero, which the central system never gives, and
 * every later message of the transaction gets the real id once it is known.
 */
final class TransactionQueue {

  /** Sends one message to the central system and returns its answer. */
  interface Sender {
    Object send(Action action, Object request) throws InterruptedException;
  }

  private record Entry(Action action, Object request, int provisionalId) {}

  private final Deque<Entry> pending = new ArrayDeque<>();
  // The real id of each transaction started offline, by its provisional id. Kept after the stop:
  // the stop may be sent live, outside the queue, and two numbers per offline session cost nothing.
  private final Map<Integer, Integer> realIds = new HashMap<>();
  private int lastProvisionalId;

  /**
   * Queues a start.
   *
   * @return the provisional id of its transaction
   */
  int start(StartTransactionRequest start) {
    lastProvisionalId--;
    pending.addLast(new Entry(Action.START_TRANSACTION, start, lastProvisionalId));
    return lastProvisionalId;
  }

  /** Queues the readings or the stop of a transaction. */
  void add(Action action, Object request) {
    if (!(request instanceof MeterValuesRequest || request instanceof StopTransactionRequest)) {
      throw new IllegalArgumentException("Not a message of a started transaction: " + action);
    }
    pending.addLast(new Entry(action, request, 0));
  }

  boolean isEmpty() {
    return pending.isEmpty();
  }

  /**
   * Sends the queued messages in order, each with the real id of its transaction. A message that
   * fails stays first in the queue, to be sent again.
   */
  void sendAll(Sender sender) throws InterruptedException {
    while (!pending.isEmpty()) {
      Entry entry = pending.getFirst();
      Object answer = sender.send(entry.action(), withRealId(entry.request()));
      pending.removeFirst();
      if (answer instanceof StartTransactionResponse started) {
        realIds.put(entry.provisionalId(), started.transactionId());
      }
    }
  }

  /**
   * The request with the real id of its transaction, when the transaction started offline and the
   * central system has answered its start since. A session that goes on after the queue was sent
   * still knows only the provisional id.
   */
  Object withRealId(Object request) {
    return switch (request) {
      case MeterValuesRequest readings when isProvisional(readings.transactionId()) ->
          new MeterValuesRequest(
              readings.connectorId(), realId(readings.transactionId()), readings.meterValue());
      case StopTransactionRequest stop when isProvisional(stop.transactionId()) ->
          new StopTransactionRequest(
              stop.idTag(),
              stop.meterStop(),
              stop.timestamp(),
              realId(stop.transactionId()),
              stop.reason(),
              stop.transactionData());
      default -> request;
    };
  }

  private static boolean isProvisional(@Nullable Integer transactionId) {
    return transactionId != null && transactionId < 0;
  }

  private int realId(@Nullable Integer provisionalId) {
    Integer realId = realIds.get(provisionalId);
    if (realId == null) {
      throw new IllegalStateException(
          "Transaction " + provisionalId + " has no id: its start was not answered");
    }
    return realId;
  }
}
