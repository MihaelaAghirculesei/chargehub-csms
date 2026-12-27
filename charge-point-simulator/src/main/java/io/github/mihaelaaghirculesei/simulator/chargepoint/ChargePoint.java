package io.github.mihaelaaghirculesei.simulator.chargepoint;

import io.github.mihaelaaghirculesei.ocpp.message.AuthorizationStatus;
import io.github.mihaelaaghirculesei.ocpp.message.AuthorizeRequest;
import io.github.mihaelaaghirculesei.ocpp.message.AuthorizeResponse;
import io.github.mihaelaaghirculesei.ocpp.message.BootNotificationRequest;
import io.github.mihaelaaghirculesei.ocpp.message.BootNotificationResponse;
import io.github.mihaelaaghirculesei.ocpp.message.ChargePointStatus;
import io.github.mihaelaaghirculesei.ocpp.message.HeartbeatResponse;
import io.github.mihaelaaghirculesei.ocpp.message.IdTagInfo;
import io.github.mihaelaaghirculesei.ocpp.message.OcppMessages;
import io.github.mihaelaaghirculesei.ocpp.message.RegistrationStatus;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStartStopStatus;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStartTransactionRequest;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStartTransactionResponse;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStopTransactionRequest;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStopTransactionResponse;
import io.github.mihaelaaghirculesei.ocpp.message.StartTransactionRequest;
import io.github.mihaelaaghirculesei.ocpp.message.StartTransactionResponse;
import io.github.mihaelaaghirculesei.ocpp.message.StatusNotificationRequest;
import io.github.mihaelaaghirculesei.ocpp.message.StopTransactionRequest;
import io.github.mihaelaaghirculesei.ocpp.message.StopTransactionResponse;
import io.github.mihaelaaghirculesei.ocpp.payload.Action;
import io.github.mihaelaaghirculesei.simulator.chargepoint.CsmsConnection.Command;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.random.RandomGenerator;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * A simulated charge point: it boots, reports its connectors, then sends heartbeats and, when it
 * has a {@link SessionPlan}, charges. When the connection fails it connects again, like a real
 * charge point, and goes on with the charging session it was in. If its plan says so, it charges on
 * while offline and sends the transaction messages it kept after the next boot, before any new one.
 * Not thread-safe: one thread runs it.
 */
public final class ChargePoint {

  // OCPP 1.6 lets the charge point choose when the central system sends an interval of 0.
  static final Duration OWN_INTERVAL = Duration.ofMinutes(5);

  private static final BootNotificationRequest BOOT_NOTIFICATION =
      new BootNotificationRequest(
          "ChargeHub", "Simulator", null, null, null, null, null, null, null);
  private static final Logger log = LoggerFactory.getLogger(ChargePoint.class);

  private final HttpClient client;
  private final URI centralSystem;
  private final String id;
  private final @Nullable String password;
  private final Duration callTimeout;
  private final ReconnectPolicy reconnect;
  // Changed from another thread by whoever wants the faults to stop.
  private final AtomicReference<FaultPolicy> faults;
  private final Connectors connectors;
  private final Clock clock;
  private final RandomGenerator random = RandomGenerator.getDefault();
  // Read by tests from another thread.
  private final AtomicInteger failedAttempts = new AtomicInteger();
  private final Map<Integer, ChargePointStatus> reportedLast = new ConcurrentHashMap<>();
  private final @Nullable Charging charging;
  // Kept across connections, so a session goes on where it was.
  private @Nullable Deadline chargingStep;
  // Present when the charge point charges on while offline.
  private final @Nullable TransactionQueue offlineQueue;
  // The last answer for each tag, used while offline: the Authorization Cache of OCPP 1.6.
  private final Map<String, IdTagInfo> authorizationCache = new HashMap<>();

  public ChargePoint(
      HttpClient client,
      URI centralSystem,
      String id,
      @Nullable String password,
      Duration callTimeout,
      ReconnectPolicy reconnect,
      FaultPolicy faults,
      int connectors) {
    this(
        client,
        centralSystem,
        id,
        password,
        callTimeout,
        reconnect,
        faults,
        connectors,
        Clock.systemUTC(),
        null);
  }

  /**
   * @param password what the charge point proves its id with; null, it sends no credentials
   * @param clock what the charge point believes the time is, for every timestamp it sends
   * @param sessions how it charges; null, it never does
   */
  // Each parameter is a separate setting of one simulated device; grouping them in a holder
  // object would only move the same list somewhere else.
  @SuppressWarnings("java:S107")
  public ChargePoint(
      HttpClient client,
      URI centralSystem,
      String id,
      @Nullable String password,
      Duration callTimeout,
      ReconnectPolicy reconnect,
      FaultPolicy faults,
      int connectors,
      Clock clock,
      @Nullable SessionPlan sessions) {
    this.client = client;
    this.centralSystem = centralSystem;
    this.id = id;
    this.password = password;
    this.callTimeout = callTimeout;
    this.reconnect = reconnect;
    this.faults = new AtomicReference<>(faults);
    this.connectors = new Connectors(connectors);
    this.clock = clock;
    this.charging = sessions == null ? null : new Charging(id, sessions, this.connectors, clock);
    this.offlineQueue =
        sessions != null && sessions.offlineTransactions() ? new TransactionQueue() : null;
  }

  public String id() {
    return id;
  }

  int failedAttempts() {
    return failedAttempts.get();
  }

  /** The faults to produce from now on; a connection that was due to drop still does. */
  public void changeFaults(FaultPolicy faults) {
    this.faults.set(faults);
  }

  /** The status of each connector that the central system last answered for, by connector id. */
  public Map<Integer, ChargePointStatus> reportedLast() {
    return Map.copyOf(reportedLast);
  }

  /** Runs one session after the other until the thread is interrupted. */
  public void run() throws InterruptedException {
    while (!Thread.currentThread().isInterrupted()) {
      try {
        session();
      } catch (SessionFailedException e) {
        Duration wait = reconnect.waitBefore(failedAttempts.getAndIncrement(), random);
        log.warn("Charge point {} connects again in {}: {}", id, wait, e.getMessage());
        waitToConnect(wait);
      }
    }
  }

  /** Waits before connecting again, and charges on meanwhile if the plan says so. */
  private void waitToConnect(Duration wait) throws InterruptedException {
    Deadline connectAt = Deadline.after(wait);
    Charging.Link offline = offlineLink();
    while (true) {
      Deadline step = chargingStep;
      if (charging == null || offline == null || step == null) {
        Thread.sleep(connectAt.left());
        return;
      }
      Thread.sleep(Deadline.earliest(connectAt, step).left());
      if (step.passed()) {
        chargingStep = Deadline.after(charging.step(offline));
      }
      if (connectAt.passed()) {
        return;
      }
    }
  }

  private void session() throws InterruptedException {
    try (CsmsConnection connection =
        CsmsConnection.open(client, centralSystem, id, password, callTimeout)) {
      faults.get().nextDrop(random).ifPresent(connection::dropAfter);
      Duration heartbeatInterval = boot(connection);
      // A charge point that was accepted again starts its back-off from the beginning.
      failedAttempts.set(0);
      log.info("Charge point {} accepted, heartbeat every {}", id, heartbeatInterval);
      report(connection, connectors.reports(clock.instant()));
      // Before any new transaction message, so the central system gets them in the order they
      // happened. A failure leaves the rest queued for the next boot.
      if (offlineQueue != null && !offlineQueue.isEmpty()) {
        log.info("Charge point {} sends the transaction messages it kept while offline", id);
        offlineQueue.sendAll((action, request) -> sendQueued(connection, action, request));
      }
      Deadline heartbeat = Deadline.after(heartbeatInterval);
      Charging.Link link = link(connection);
      if (charging != null && chargingStep == null) {
        chargingStep = Deadline.after(charging.firstWait());
      }
      while (!Thread.currentThread().isInterrupted()) {
        Deadline step = chargingStep;
        obeyOrWait(
            connection, (step == null ? heartbeat : Deadline.earliest(heartbeat, step)).left());
        // Only a passed deadline acts, so the loop stays right once other deadlines share it.
        if (heartbeat.passed()) {
          call(
              connection,
              Action.HEARTBEAT,
              JsonNodeFactory.instance.objectNode(),
              HeartbeatResponse.class);
          report(connection, connectors.advance(faults.get(), random, clock.instant()));
          heartbeat = Deadline.after(heartbeatInterval);
        }
        // A step that fails keeps its passed deadline, so it is the first thing done after the
        // next boot.
        if (charging != null && step != null && step.passed()) {
          chargingStep = Deadline.after(charging.step(link));
        }
      }
    }
  }

  /** Repeats the BootNotification until accepted, as OCPP 1.6 asks while pending or rejected. */
  private Duration boot(CsmsConnection connection) throws InterruptedException {
    while (true) {
      BootNotificationResponse response =
          call(
              connection,
              Action.BOOT_NOTIFICATION,
              BOOT_NOTIFICATION,
              BootNotificationResponse.class);
      Duration interval =
          response.interval() > 0 ? Duration.ofSeconds(response.interval()) : OWN_INTERVAL;
      if (response.status() == RegistrationStatus.ACCEPTED) {
        return interval;
      }
      log.info("Charge point {} is {}, booting again in {}", id, response.status(), interval);
      Deadline bootAgain = Deadline.after(interval);
      while (!bootAgain.passed()) {
        obeyOrWait(connection, bootAgain.left());
      }
    }
  }

  private void report(CsmsConnection connection, List<StatusNotificationRequest> reports)
      throws InterruptedException {
    for (StatusNotificationRequest report : reports) {
      // StatusNotification.conf has no fields, so there is nothing to read from the answer.
      call(connection, Action.STATUS_NOTIFICATION, report, ObjectNode.class);
      reportedLast.put(report.connectorId(), report.status());
    }
  }

  private Charging.Link link(CsmsConnection connection) {
    return new Charging.Link() {
      @Override
      public <T> T call(Action action, Object request, Class<T> responseType)
          throws InterruptedException {
        // A session that started offline knows only the provisional id of its transaction.
        Object sent = offlineQueue == null ? request : offlineQueue.withRealId(request);
        T answer = ChargePoint.this.call(connection, action, sent, responseType);
        remember(sent, answer);
        return answer;
      }

      @Override
      public void report(StatusNotificationRequest report) throws InterruptedException {
        ChargePoint.this.report(connection, List.of(report));
      }
    };
  }

  /**
   * How the steps go on while offline. A tag is accepted when the central system last accepted it,
   * as OCPP 1.6 allows with its Authorization Cache; a tag it never answered for does not charge.
   * Transaction messages wait in the queue, with an answer made up for the session to go on.
   */
  private Charging.@Nullable Link offlineLink() {
    TransactionQueue queue = offlineQueue;
    if (queue == null) {
      return null;
    }
    return new Charging.Link() {
      @Override
      public <T> T call(Action action, Object request, Class<T> responseType) {
        Object answer =
            switch (request) {
              case AuthorizeRequest authorize -> new AuthorizeResponse(cached(authorize.idTag()));
              case StartTransactionRequest start ->
                  new StartTransactionResponse(cached(start.idTag()), queue.start(start));
              default -> {
                queue.add(action, request);
                yield action == Action.STOP_TRANSACTION
                    ? new StopTransactionResponse(null)
                    : JsonNodeFactory.instance.objectNode();
              }
            };
        return responseType.cast(answer);
      }

      @Override
      public void report(StatusNotificationRequest report) {
        // Lost on purpose: the report of all connectors after the next boot carries the status.
      }
    };
  }

  private Object sendQueued(CsmsConnection connection, Action action, Object request)
      throws InterruptedException {
    Object answer =
        switch (action) {
          case START_TRANSACTION ->
              call(connection, action, request, StartTransactionResponse.class);
          case STOP_TRANSACTION -> call(connection, action, request, StopTransactionResponse.class);
          // MeterValues.conf has no fields, so there is nothing to read from the answer.
          default -> call(connection, action, request, ObjectNode.class);
        };
    remember(request, answer);
    return answer;
  }

  /**
   * Keeps what an answer says about a tag, and logs each transaction the central system answered a
   * start or a stop of. deploy/check-invariants.sh reads these two lines as what the charge points
   * saw, so their wording is part of that check.
   */
  private void remember(Object request, Object answer) {
    switch (request) {
      case AuthorizeRequest authorize when answer instanceof AuthorizeResponse authorized ->
          authorizationCache.put(authorize.idTag(), authorized.idTagInfo());
      case StartTransactionRequest start
          when answer instanceof StartTransactionResponse started -> {
        authorizationCache.put(start.idTag(), started.idTagInfo());
        log.info("Charge point {} got transaction {}", id, started.transactionId());
      }
      case StopTransactionRequest stop when answer instanceof StopTransactionResponse ->
          log.info("Charge point {} ended transaction {}", id, stop.transactionId());
      default -> {
        // Other answers say nothing about the tag.
      }
    }
  }

  private IdTagInfo cached(String idTag) {
    return authorizationCache.getOrDefault(
        idTag, new IdTagInfo(AuthorizationStatus.INVALID, null, null));
  }

  private <T> T call(
      CsmsConnection connection, Action action, Object request, Class<T> responseType)
      throws InterruptedException {
    return faults.get().duplicatesNextCall(random)
        ? connection.callTwice(action, request, responseType)
        : connection.call(action, request, responseType);
  }

  /**
   * Waits for the given time, or until a command of the central system arrived and was carried out.
   * Waiting on the connection instead of sleeping notices a lost connection at once.
   */
  private void obeyOrWait(CsmsConnection connection, Duration interval)
      throws InterruptedException {
    Optional<Command> command = connection.nextCommand(interval);
    if (command.isPresent()) {
      obey(connection, command.get());
    }
  }

  // Runs on the thread of the charge point, so a command never races a step of the session.
  private void obey(CsmsConnection connection, Command command) {
    Charging session = charging;
    boolean accepted;
    Object answer;
    switch (command.action()) {
      case REMOTE_START_TRANSACTION -> {
        RemoteStartTransactionRequest start =
            OcppMessages.read(command.payload(), RemoteStartTransactionRequest.class);
        accepted = session != null && session.remoteStart(start.idTag(), start.connectorId());
        answer = new RemoteStartTransactionResponse(status(accepted));
      }
      case REMOTE_STOP_TRANSACTION -> {
        RemoteStopTransactionRequest stop =
            OcppMessages.read(command.payload(), RemoteStopTransactionRequest.class);
        accepted = session != null && session.remoteStop(stop.transactionId());
        answer = new RemoteStopTransactionResponse(status(accepted));
      }
      default -> throw new IllegalArgumentException("Not a command: " + command.action());
    }
    log.info("Charge point {} answers {} with {}", id, command.action(), status(accepted));
    // Answered before the step it causes is sent, as OCPP 1.6 asks.
    connection.answer(command, answer);
    if (accepted) {
      chargingStep = Deadline.after(Duration.ZERO);
    }
  }

  private static RemoteStartStopStatus status(boolean accepted) {
    return accepted ? RemoteStartStopStatus.ACCEPTED : RemoteStartStopStatus.REJECTED;
  }
}
