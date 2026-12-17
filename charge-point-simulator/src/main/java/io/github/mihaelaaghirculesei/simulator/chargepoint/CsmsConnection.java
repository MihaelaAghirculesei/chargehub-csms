package io.github.mihaelaaghirculesei.simulator.chargepoint;

import io.github.mihaelaaghirculesei.ocpp.call.PendingCalls;
import io.github.mihaelaaghirculesei.ocpp.frame.Call;
import io.github.mihaelaaghirculesei.ocpp.frame.CallError;
import io.github.mihaelaaghirculesei.ocpp.frame.CallResult;
import io.github.mihaelaaghirculesei.ocpp.frame.ErrorCode;
import io.github.mihaelaaghirculesei.ocpp.frame.FrameCodec;
import io.github.mihaelaaghirculesei.ocpp.frame.FrameDecodingException;
import io.github.mihaelaaghirculesei.ocpp.frame.OcppFrame;
import io.github.mihaelaaghirculesei.ocpp.message.OcppMessages;
import io.github.mihaelaaghirculesei.ocpp.payload.Action;
import io.github.mihaelaaghirculesei.ocpp.payload.PayloadType;
import io.github.mihaelaaghirculesei.ocpp.payload.PayloadValidator;
import io.github.mihaelaaghirculesei.ocpp.payload.PayloadViolation;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** The WebSocket of one charge point to the central system. Thread-safe. */
public final class CsmsConnection implements AutoCloseable {

  /** A call of the central system that the charge point must answer. */
  public record Command(String messageId, Action action, ObjectNode payload) {}

  static final String SUBPROTOCOL = "ocpp1.6";

  /** The calls of the central system the simulator acts on; every other one is refused. */
  static final Set<Action> COMMANDS =
      EnumSet.of(Action.REMOTE_START_TRANSACTION, Action.REMOTE_STOP_TRANSACTION);

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
  private static final FrameCodec CODEC = new FrameCodec();
  private static final PayloadValidator VALIDATOR = PayloadValidator.ocpp16();
  private static final Logger log = LoggerFactory.getLogger(CsmsConnection.class);
  // Put in the queue when the connection closes, to wake whoever waits for a command.
  private static final Command CLOSED =
      new Command("", Action.HEARTBEAT, JsonNodeFactory.instance.objectNode());

  private final String chargePointId;
  private final PendingCalls pendingCalls;
  private final CountDownLatch closed = new CountDownLatch(1);
  // Commands are read on the thread of the WebSocket and carried out on the thread of the charge
  // point, the only one that changes its state.
  private final BlockingQueue<Command> commands = new LinkedBlockingQueue<>();
  private final Object sendLock = new Object();
  // The JDK client refuses a send while the previous one is still running, so sends are chained.
  private CompletableFuture<?> lastSend = CompletableFuture.completedFuture(null);
  private final AtomicReference<CompletableFuture<?>> drop =
      new AtomicReference<>(CompletableFuture.completedFuture(null));
  // The second answer to a call sent twice matches nothing, and is no reason for a warning.
  private final AtomicReference<@Nullable String> duplicated = new AtomicReference<>();
  private @Nullable WebSocket webSocket;

  private CsmsConnection(String chargePointId, Duration callTimeout) {
    this.chargePointId = chargePointId;
    this.pendingCalls = new PendingCalls(callTimeout);
  }

  /**
   * Opens the connection to {@code centralSystem/chargePointId}, as OCPP-J 1.6 asks.
   *
   * @param password sent with the charge point id as HTTP Basic credentials, as security profile 1
   *     of OCPP asks; null sends none
   * @throws SessionFailedException if the connection fails, or the central system does not accept
   *     the ocpp1.6 subprotocol
   */
  public static CsmsConnection open(
      HttpClient client,
      URI centralSystem,
      String chargePointId,
      @Nullable String password,
      Duration callTimeout) {
    CsmsConnection connection = new CsmsConnection(chargePointId, callTimeout);
    String base = centralSystem.toString();
    URI uri = URI.create(base + (base.endsWith("/") ? "" : "/") + chargePointId);
    WebSocket.Builder builder =
        client.newWebSocketBuilder().subprotocols(SUBPROTOCOL).connectTimeout(CONNECT_TIMEOUT);
    if (password != null) {
      builder.header("Authorization", basic(chargePointId, password));
    }
    WebSocket webSocket;
    try {
      webSocket = builder.buildAsync(uri, connection.new Listener()).join();
    } catch (CompletionException e) {
      throw new SessionFailedException("Cannot connect to " + uri, e.getCause());
    }
    connection.webSocket = webSocket;
    // A server that knows none of the offered subprotocols still completes the handshake.
    if (!SUBPROTOCOL.equals(webSocket.getSubprotocol())) {
      connection.close();
      throw new SessionFailedException("Central system did not accept " + SUBPROTOCOL, null);
    }
    return connection;
  }

  /**
   * Sends a request and waits for the answer. Only one call at a time, as OCPP-J requires.
   *
   * @throws SessionFailedException if the call is refused, times out, or the connection closes
   */
  public <T> T call(Action action, Object request, Class<T> responseType)
      throws InterruptedException {
    return call(action, request, responseType, false);
  }

  /**
   * Like {@link #call}, but sends the request twice with the same message id, as a charge point
   * does when it repeats a call it thinks was lost.
   */
  public <T> T callTwice(Action action, Object request, Class<T> responseType)
      throws InterruptedException {
    return call(action, request, responseType, true);
  }

  private <T> T call(Action action, Object request, Class<T> responseType, boolean twice)
      throws InterruptedException {
    ObjectNode payload = OcppMessages.write(request);
    requireValid(action, PayloadType.REQUEST, payload);
    Call call = new Call(UUID.randomUUID().toString(), action.wireName(), payload);
    CompletableFuture<CallResult> answer = pendingCalls.begin(chargePointId, call);
    // After the close frame the JDK keeps the output open for a moment, so a send can still succeed
    // and the call would wait for its whole timeout.
    if (closed.getCount() == 0) {
      pendingCalls.connectionClosed(chargePointId);
    }
    String frame = CODEC.encode(call);
    send(Objects.requireNonNull(webSocket), frame);
    if (twice) {
      duplicated.set(call.messageId());
      send(webSocket, frame);
    }
    CallResult result;
    try {
      result = answer.get();
    } catch (ExecutionException e) {
      throw new SessionFailedException(action + " failed", e.getCause());
    }
    requireValid(action, PayloadType.RESPONSE, result.payload());
    return OcppMessages.read(result.payload(), responseType);
  }

  private static String basic(String chargePointId, String password) {
    byte[] credentials = (chargePointId + ":" + password).getBytes(StandardCharsets.UTF_8);
    return "Basic " + Base64.getEncoder().encodeToString(credentials);
  }

  /**
   * Waits until the connection closes, at most for the given time.
   *
   * @return true if the connection is closed
   */
  public boolean awaitClosed(Duration timeout) throws InterruptedException {
    // In nanoseconds: a timeout cut to whole milliseconds would end the wait early.
    return closed.await(timeout.toNanos(), TimeUnit.NANOSECONDS);
  }

  /**
   * Waits for the next command of the central system, at most for the given time.
   *
   * @return the command, or empty when the time passed first
   * @throws SessionFailedException when the connection closes
   */
  public Optional<Command> nextCommand(Duration timeout) throws InterruptedException {
    Command command = commands.poll(timeout.toNanos(), TimeUnit.NANOSECONDS);
    // The connection is marked closed before CLOSED is queued, so this catches it too.
    if (closed.getCount() == 0) {
      // Left for the next wait, which must fail as well.
      commands.offer(CLOSED);
      throw new SessionFailedException("Connection lost", null);
    }
    return Optional.ofNullable(command);
  }

  /**
   * Answers a command. An answer that breaks its schema fails the session, as a call does.
   *
   * @throws SessionFailedException when the answer is not valid
   */
  public void answer(Command command, Object response) {
    ObjectNode payload = OcppMessages.write(response);
    requireValid(command.action(), PayloadType.RESPONSE, payload);
    send(
        Objects.requireNonNull(webSocket),
        CODEC.encode(new CallResult(command.messageId(), payload)));
  }

  /**
   * Drops the connection after the given time without a close frame, as a failing network would.
   * Calls in progress fail at once, as they do when the central system closes the connection.
   */
  public void dropAfter(Duration delay) {
    drop.set(
        CompletableFuture.runAsync(
            this::drop,
            CompletableFuture.delayedExecutor(delay.toMillis(), TimeUnit.MILLISECONDS)));
  }

  private void drop() {
    log.info("Dropping the connection of {} on purpose", chargePointId);
    Objects.requireNonNull(webSocket).abort();
    // An aborted WebSocket tells its listener nothing.
    closed();
  }

  @Override
  public void close() {
    drop.get().cancel(false);
    // Set by open before anyone can call close. When the output is already closed the future just
    // fails: nothing to do, the connection is going away anyway.
    var _ = Objects.requireNonNull(webSocket).sendClose(WebSocket.NORMAL_CLOSURE, "");
    closed();
  }

  // A broken message is caught on the side that produced it, see docs/adr/0010.
  private static void requireValid(Action action, PayloadType type, ObjectNode payload) {
    Optional<PayloadViolation> violation = VALIDATOR.validate(action.wireName(), type, payload);
    if (violation.isPresent()) {
      throw new SessionFailedException(
          action + " " + type + " is invalid: " + violation.get().description(), null);
    }
  }

  private void send(WebSocket webSocket, String text) {
    synchronized (sendLock) {
      lastSend =
          lastSend
              .exceptionally(e -> null)
              .thenCompose(previous -> webSocket.sendText(text, true))
              .whenComplete((sent, failure) -> {
                if (failure != null) {
                  closed();
                }
              });
    }
  }

  private void closed() {
    // Marked closed first: a call that begins after the pending calls were failed sees it.
    closed.countDown();
    pendingCalls.connectionClosed(chargePointId);
    commands.offer(CLOSED);
  }

  private final class Listener implements WebSocket.Listener {

    private final StringBuilder text = new StringBuilder();

    @Override
    public @Nullable CompletionStage<?> onText(
        WebSocket webSocket, CharSequence data, boolean last) {
      // A frame can arrive in several parts; only the last one completes it.
      text.append(data);
      if (last) {
        String frame = text.toString();
        text.setLength(0);
        received(webSocket, frame);
      }
      webSocket.request(1);
      return null;
    }

    private void received(WebSocket webSocket, String message) {
      OcppFrame frame;
      try {
        frame = CODEC.decode(message);
      } catch (FrameDecodingException e) {
        log.warn("Dropping a malformed frame sent to {}: {}", chargePointId, e.errorCode());
        return;
      }
      boolean matched =
          switch (frame) {
            case CallResult result -> pendingCalls.answer(chargePointId, result);
            case CallError error -> pendingCalls.answer(chargePointId, error);
            case Call call -> {
              received(webSocket, call);
              yield true;
            }
          };
      if (!matched && !frame.messageId().equals(duplicated.get())) {
        log.warn("Dropping an answer to {} that matches no outstanding call", chargePointId);
      }
    }

    private void received(WebSocket webSocket, Call call) {
      Optional<Action> action = Action.fromWireName(call.action());
      if (action.isEmpty() || !COMMANDS.contains(action.get())) {
        // Answering at once spares the central system its call timeout. OCPP-J 1.6 tells an
        // action it does not know from one it knows but does not support.
        refuse(
            webSocket,
            call,
            action.isEmpty() ? ErrorCode.NOT_IMPLEMENTED : ErrorCode.NOT_SUPPORTED,
            "Not supported by the simulator");
        return;
      }
      Optional<PayloadViolation> violation =
          VALIDATOR.validate(call.action(), PayloadType.REQUEST, call.payload());
      if (violation.isPresent()) {
        refuse(webSocket, call, violation.get().errorCode(), violation.get().description());
        return;
      }
      commands.add(new Command(call.messageId(), action.get(), call.payload()));
    }

    private void refuse(WebSocket webSocket, Call call, ErrorCode errorCode, String description) {
      send(
          webSocket,
          CODEC.encode(
              new CallError(
                  call.messageId(),
                  errorCode,
                  description,
                  JsonNodeFactory.instance.objectNode())));
    }

    @Override
    public @Nullable CompletionStage<?> onClose(
        WebSocket webSocket, int statusCode, String reason) {
      closed();
      return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
      closed();
    }
  }
}
