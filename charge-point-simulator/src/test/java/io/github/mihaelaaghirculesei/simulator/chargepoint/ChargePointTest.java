package io.github.mihaelaaghirculesei.simulator.chargepoint;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.github.mihaelaaghirculesei.ocpp.frame.Call;
import io.github.mihaelaaghirculesei.ocpp.frame.CallResult;
import io.github.mihaelaaghirculesei.ocpp.frame.OcppFrame;
import io.github.mihaelaaghirculesei.ocpp.message.ChargePointStatus;
import io.github.mihaelaaghirculesei.ocpp.message.OcppMessages;
import io.github.mihaelaaghirculesei.ocpp.message.RegistrationStatus;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStartTransactionRequest;
import io.github.mihaelaaghirculesei.ocpp.message.RemoteStopTransactionRequest;
import io.github.mihaelaaghirculesei.simulator.FakeCentralSystem;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.node.JsonNodeFactory;

class ChargePointTest {

  private static final Duration WAIT = Duration.ofSeconds(5);
  private static final HttpClient CLIENT = HttpClient.newHttpClient();
  // Short and without a random part, so the tests see the reconnection quickly.
  private static final ReconnectPolicy QUICK_RECONNECT =
      new ReconnectPolicy(Duration.ofMillis(50), Duration.ZERO, 0);

  private final FakeCentralSystem centralSystem = FakeCentralSystem.start();
  private final AtomicReference<@Nullable Throwable> failure = new AtomicReference<>();
  private @Nullable Thread running;
  // The call nextCall returned last.
  private Call lastCall = new Call("none", "None", JsonNodeFactory.instance.objectNode());

  @AfterEach
  void stop() throws InterruptedException {
    if (running != null) {
      running.interrupt();
      running.join(WAIT);
    }
    centralSystem.close();
  }

  @AfterAll
  static void closeClient() {
    CLIENT.close();
  }

  @Test
  void bootsThenSendsHeartbeatsAtTheIntervalFromTheResponse() throws Exception {
    centralSystem.answerBootsWith(1);
    run();

    Call boot = nextCall();
    assertThat(boot.action()).isEqualTo("BootNotification");
    assertThat(boot.payload().path("chargePointVendor").stringValue()).isEqualTo("ChargeHub");
    assertThat(nextCall().action()).isEqualTo("Heartbeat");
    long first = System.nanoTime();
    assertThat(nextCall().action()).isEqualTo("Heartbeat");
    assertThat(Duration.ofNanos(System.nanoTime() - first)).isGreaterThan(Duration.ofMillis(900));
  }

  @Test
  void bootsAgainUntilAccepted() throws Exception {
    centralSystem.answerBootsWith(1, RegistrationStatus.PENDING, RegistrationStatus.REJECTED);
    run();

    assertThat(nextCall().action()).isEqualTo("BootNotification");
    assertThat(nextCall().action()).isEqualTo("BootNotification");
    assertThat(nextCall().action()).isEqualTo("BootNotification");
    assertThat(nextCall().action()).isEqualTo("Heartbeat");
  }

  @Test
  void waitsItsOwnIntervalWhenTheCentralSystemSendsZero() throws Exception {
    centralSystem.answerBootsWith(0);
    run();
    nextCall();

    Duration quietPeriod = Duration.ofSeconds(2);
    assertThatThrownBy(() -> centralSystem.nextFrame(quietPeriod))
        .isInstanceOf(AssertionError.class);
  }

  @Test
  void connectsAgainAtOnceWhenTheConnectionIsLost() throws Exception {
    centralSystem.answerBootsWith(300);
    run();
    nextCall();

    centralSystem.disconnect();

    // The heartbeat interval is 300s: a boot within the wait shows the loss was noticed at once.
    assertThat(nextCall().action()).isEqualTo("BootNotification");
    assertThat(failure.get()).isNull();
  }

  @Test
  void keepsTryingUntilTheCentralSystemIsBackThenStartsTheBackOffOver() throws Exception {
    URI url = centralSystem.url();
    centralSystem.close();
    ChargePoint chargePoint =
        new ChargePoint(
            CLIENT,
            url,
            "CP-TEST",
            null,
            WAIT,
            new ReconnectPolicy(Duration.ofMillis(10), Duration.ZERO, 3),
            FaultPolicy.NONE,
            0);
    run(chargePoint);
    await().atMost(WAIT).until(() -> chargePoint.failedAttempts() >= 3);

    try (FakeCentralSystem restarted = FakeCentralSystem.start(url.getPort())) {
      restarted.answerBootsWith(300);

      assertThat(((Call) restarted.nextFrame(WAIT)).action()).isEqualTo("BootNotification");
      await().atMost(WAIT).until(() -> chargePoint.failedAttempts() == 0);
      assertThat(failure.get()).isNull();
    }
  }

  @Test
  void dropsItsConnectionAtRandomTimesAndConnectsAgain() throws Exception {
    centralSystem.answerBootsWith(300);
    run(new FaultPolicy(Duration.ofMillis(200), 0, 0));

    // The heartbeat interval is 300s: every boot after the first one follows a drop.
    for (int boot = 0; boot < 3; boot++) {
      assertThat(nextCall().action()).isEqualTo("BootNotification");
    }
    assertThat(failure.get()).isNull();
  }

  @Test
  void sendsEveryCallTwiceWhenAlwaysDuplicating() throws Exception {
    centralSystem.answerBootsWith(1);
    run(new FaultPolicy(null, 1, 0));

    for (String action : List.of("BootNotification", "Heartbeat")) {
      Call first = nextCall();
      Call second = nextCall();
      assertThat(first.action()).isEqualTo(action);
      assertThat(second).isEqualTo(first);
    }
    assertThat(failure.get()).isNull();
  }

  @Test
  void reportsItsConnectorsAfterBootThenSendsHeartbeats() throws Exception {
    centralSystem.answerBootsWith(1);
    run(FaultPolicy.NONE, 2);

    assertThat(nextCall().action()).isEqualTo("BootNotification");
    for (int connector = 1; connector <= 2; connector++) {
      Call report = nextCall();
      assertThat(report.action()).isEqualTo("StatusNotification");
      assertThat(report.payload().path("connectorId").intValue()).isEqualTo(connector);
      assertThat(report.payload().path("status").stringValue()).isEqualTo("Available");
      assertThat(report.payload().path("errorCode").stringValue()).isEqualTo("NoError");
    }
    assertThat(nextCall().action()).isEqualTo("Heartbeat");
    assertThat(failure.get()).isNull();
  }

  @Test
  void faultsAConnectorWithAnErrorCodeAndBringsItBack() throws Exception {
    centralSystem.answerBootsWith(1);
    run(new FaultPolicy(null, 0, 1), 1);

    assertThat(nextCall().action()).isEqualTo("BootNotification");
    assertThat(nextCall().payload().path("status").stringValue()).isEqualTo("Available");
    assertThat(nextCall().action()).isEqualTo("Heartbeat");

    Call faulted = nextCall();
    assertThat(faulted.payload().path("status").stringValue()).isEqualTo("Faulted");
    assertThat(faulted.payload().path("errorCode").stringValue()).isNotEqualTo("NoError");
    assertThat(nextCall().action()).isEqualTo("Heartbeat");

    Call recovered = nextCall();
    assertThat(recovered.payload().path("status").stringValue()).isEqualTo("Available");
    assertThat(recovered.payload().path("errorCode").stringValue()).isEqualTo("NoError");
    assertThat(failure.get()).isNull();
  }

  @Test
  void stopsFaultingOnceTheFaultsAreChangedAndRemembersWhatItReported() {
    centralSystem.answerBootsWith(1);
    ChargePoint chargePoint =
        new ChargePoint(
            CLIENT,
            centralSystem.url(),
            "CP-TEST",
            null,
            WAIT,
            QUICK_RECONNECT,
            new FaultPolicy(null, 0, 1),
            1);
    run(chargePoint);
    await()
        .atMost(WAIT)
        .until(() -> chargePoint.reportedLast().get(1) == ChargePointStatus.FAULTED);

    chargePoint.changeFaults(FaultPolicy.NONE);

    await()
        .atMost(WAIT)
        .until(() -> chargePoint.reportedLast().get(1) == ChargePointStatus.AVAILABLE);
    Duration threeHeartbeats = Duration.ofSeconds(3);
    await()
        .during(threeHeartbeats)
        .atMost(threeHeartbeats.plus(WAIT))
        .until(() -> chargePoint.reportedLast().get(1) == ChargePointStatus.AVAILABLE);
    assertThat(failure.get()).isNull();
  }

  @Test
  void reportsItsConnectorsAgainAfterConnectingAgain() throws Exception {
    centralSystem.answerBootsWith(300);
    run(FaultPolicy.NONE, 1);
    assertThat(nextCall().action()).isEqualTo("BootNotification");
    assertThat(nextCall().action()).isEqualTo("StatusNotification");

    centralSystem.disconnect();

    assertThat(nextCall().action()).isEqualTo("BootNotification");
    assertThat(nextCall().action()).isEqualTo("StatusNotification");
    assertThat(failure.get()).isNull();
  }

  @Test
  void timestampsItsReportsWithItsOwnClock() throws Exception {
    Instant wrongTime = Instant.parse("2020-01-01T00:00:00Z");
    centralSystem.answerBootsWith(300);
    run(
        new ChargePoint(
            CLIENT,
            centralSystem.url(),
            "CP-TEST",
            null,
            WAIT,
            QUICK_RECONNECT,
            FaultPolicy.NONE,
            1,
            Clock.fixed(wrongTime, ZoneOffset.UTC),
            null));

    assertThat(nextCall().action()).isEqualTo("BootNotification");
    assertThat(Instant.parse(nextCall().payload().path("timestamp").stringValue()))
        .isEqualTo(wrongTime);
    assertThat(failure.get()).isNull();
  }

  @Test
  void chargesBetweenItsHeartbeatsWithTheStatusOfTheConnector() throws Exception {
    centralSystem.answerBootsWith(300);
    run(charging(Duration.ofMillis(300), Duration.ofMillis(100)));

    assertThat(actionsUntilAndWith("StopTransaction"))
        .containsExactly(
            "BootNotification",
            "StatusNotification Available",
            "Authorize",
            "StatusNotification Preparing",
            "StartTransaction",
            "StatusNotification Charging",
            "MeterValues",
            "MeterValues",
            "StatusNotification Finishing",
            "StopTransaction");
    assertThat(actionsUntilAndWith("StartTransaction"))
        .containsExactly(
            "StatusNotification Available",
            "Authorize",
            "StatusNotification Preparing",
            "StartTransaction");
    assertThat(failure.get()).isNull();
  }

  @Test
  void goesOnWithItsSessionAfterConnectingAgain() throws Exception {
    centralSystem.answerBootsWith(300);
    run(charging(Duration.ofSeconds(1), Duration.ofHours(1)));
    actionsUntilAndWith("StatusNotification Charging");

    centralSystem.disconnect();

    assertThat(actionsUntilAndWith("StopTransaction"))
        .containsExactly(
            "BootNotification",
            "StatusNotification Charging",
            "StatusNotification Finishing",
            "StopTransaction");
    assertThat(failure.get()).isNull();
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  void chargesOfflineAndSendsWhatItKeptAfterTheNextBoot(CapturedOutput output) throws Exception {
    centralSystem.answerBootsWith(300);
    // Offline for 3 s: the first session stops after 2 s, the next one starts 100 ms later, and it
    // is still charging when the charge point is connected again. About a second of slack on each
    // side, so a busy machine that notices the drop or runs a step late keeps the same order.
    Duration offline = Duration.ofSeconds(3);
    run(chargePoint(Duration.ofSeconds(2), new ReconnectPolicy(offline, Duration.ZERO, 0), true));
    actionsUntilAndWith("StatusNotification Charging");

    centralSystem.disconnect();

    List<Call> calls = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      // The time offline comes on top of the usual wait.
      calls.add((Call) centralSystem.nextFrame(offline.plus(WAIT)));
    }
    assertThat(calls)
        .extracting(ChargePointTest::label)
        .containsExactly(
            "BootNotification",
            "StatusNotification Charging",
            "StopTransaction",
            "StartTransaction",
            "StatusNotification Finishing",
            "StopTransaction");
    // The central system numbers transactions from 1; the second one started offline.
    assertThat(calls.get(2).payload().path("transactionId").intValue()).isEqualTo(1);
    assertThat(calls.get(5).payload().path("transactionId").intValue()).isEqualTo(2);
    // With the real id, also for the transaction that started offline (docs/adr/0033).
    await()
        .atMost(WAIT)
        .untilAsserted(() ->
            assertThat(output)
                .contains(
                    "Charge point CP-TEST got transaction 1",
                    "Charge point CP-TEST ended transaction 1",
                    "Charge point CP-TEST got transaction 2",
                    "Charge point CP-TEST ended transaction 2"));
    assertThat(failure.get()).isNull();
  }

  @Test
  void startsChargingOnRequestWithTheTagItWasGiven() throws Exception {
    centralSystem.answerBootsWith(300);
    run(idle());
    actionsUntilAndWith("StatusNotification Available");

    centralSystem.send(remoteStart("start-1", 1));

    assertThat(answer("start-1")).isEqualTo("Accepted");
    // Without Authorize: the central system already knows the tag it sent.
    assertThat(actionsUntilAndWith("StartTransaction"))
        .containsExactly("StatusNotification Preparing", "StartTransaction");
    assertThat(lastCall.payload().path("idTag").stringValue()).isEqualTo("REMOTE-TAG");
    assertThat(lastCall.payload().path("connectorId").intValue()).isEqualTo(1);
    assertThat(failure.get()).isNull();
  }

  @Test
  void refusesToStartWhileChargingOrOnAConnectorItDoesNotHave() throws Exception {
    centralSystem.answerBootsWith(300);
    run(idle());
    actionsUntilAndWith("StatusNotification Available");

    centralSystem.send(remoteStart("start-2", 2));
    assertThat(answer("start-2")).isEqualTo("Rejected");

    centralSystem.send(remoteStart("start-1", null));
    assertThat(answer("start-1")).isEqualTo("Accepted");
    actionsUntilAndWith("StatusNotification Charging");
    centralSystem.send(remoteStart("start-3", null));
    assertThat(answer("start-3")).isEqualTo("Rejected");
    assertThat(failure.get()).isNull();
  }

  @Test
  void stopsItsTransactionOnRequestAndNoOtherOne() throws Exception {
    centralSystem.answerBootsWith(300);
    run(idle());
    actionsUntilAndWith("StatusNotification Available");
    centralSystem.send(remoteStart("start-1", 1));
    answer("start-1");
    actionsUntilAndWith("StatusNotification Charging");

    centralSystem.send(remoteStop("stop-99", 99));
    assertThat(answer("stop-99")).isEqualTo("Rejected");
    centralSystem.send(remoteStop("stop-1", 1));

    assertThat(answer("stop-1")).isEqualTo("Accepted");
    // The session was planned to charge for an hour: it stops at once instead.
    assertThat(actionsUntilAndWith("StopTransaction"))
        .containsExactly("StatusNotification Finishing", "StopTransaction");
    assertThat(lastCall.payload().path("reason").stringValue()).isEqualTo("Remote");
    assertThat(lastCall.payload().has("idTag")).isFalse();
    assertThat(actionsUntilAndWith("StatusNotification Available"))
        .containsExactly("StatusNotification Available");
    assertThat(failure.get()).isNull();
  }

  @Test
  void refusesRemoteCommandsWhenItHasNoSessionsToRun() throws Exception {
    centralSystem.answerBootsWith(300);
    run(FaultPolicy.NONE, 1);
    actionsUntilAndWith("StatusNotification Available");

    centralSystem.send(remoteStart("start-1", 1));
    assertThat(answer("start-1")).isEqualTo("Rejected");
    centralSystem.send(remoteStop("stop-1", 1));
    assertThat(answer("stop-1")).isEqualTo("Rejected");
    assertThat(failure.get()).isNull();
  }

  @Test
  void stopsWhenItsThreadIsInterrupted() throws Exception {
    centralSystem.answerBootsWith(300);
    run();
    nextCall();

    Thread chargePoint = Objects.requireNonNull(running);
    chargePoint.interrupt();
    chargePoint.join(WAIT);

    assertThat(chargePoint.isAlive()).isFalse();
    assertThat(failure.get()).isNull();
  }

  /** A charge point with one connector that starts no session of its own within a test. */
  private ChargePoint idle() {
    return new ChargePoint(
        CLIENT,
        centralSystem.url(),
        "CP-TEST",
        null,
        WAIT,
        QUICK_RECONNECT,
        FaultPolicy.NONE,
        1,
        Clock.systemUTC(),
        new SessionPlan(
            "SIM-TAG",
            Duration.ofHours(1),
            Duration.ofHours(1),
            11_000,
            Duration.ofHours(1),
            false));
  }

  private static Call remoteStart(String messageId, @Nullable Integer connectorId) {
    return new Call(
        messageId,
        "RemoteStartTransaction",
        OcppMessages.write(new RemoteStartTransactionRequest(connectorId, "REMOTE-TAG")));
  }

  private static Call remoteStop(String messageId, int transactionId) {
    return new Call(
        messageId,
        "RemoteStopTransaction",
        OcppMessages.write(new RemoteStopTransactionRequest(transactionId)));
  }

  /** The status the charge point answered a command with: its next frame must be that answer. */
  private String answer(String messageId) throws InterruptedException {
    OcppFrame frame = centralSystem.nextFrame(WAIT);
    assertThat(frame).isInstanceOf(CallResult.class);
    assertThat(frame.messageId()).isEqualTo(messageId);
    return ((CallResult) frame).payload().path("status").stringValue();
  }

  /** A charge point with one connector that charges for the given time, with short pauses. */
  private ChargePoint charging(Duration duration, Duration meterValueInterval) {
    return chargePoint(duration, meterValueInterval, QUICK_RECONNECT, false);
  }

  /** The same, without readings, that charges on while offline if told so. */
  private ChargePoint chargePoint(
      Duration duration, ReconnectPolicy reconnect, boolean offlineTransactions) {
    return chargePoint(duration, Duration.ofHours(1), reconnect, offlineTransactions);
  }

  private ChargePoint chargePoint(
      Duration duration,
      Duration meterValueInterval,
      ReconnectPolicy reconnect,
      boolean offlineTransactions) {
    return new ChargePoint(
        CLIENT,
        centralSystem.url(),
        "CP-TEST",
        null,
        WAIT,
        reconnect,
        FaultPolicy.NONE,
        1,
        Clock.systemUTC(),
        new SessionPlan(
            "SIM-TAG",
            duration,
            Duration.ofMillis(100),
            11_000,
            meterValueInterval,
            offlineTransactions));
  }

  /** The actions of the next calls up to the given one, each StatusNotification with its status. */
  private List<String> actionsUntilAndWith(String last) throws InterruptedException {
    List<String> actions = new ArrayList<>();
    String action;
    do {
      action = label(nextCall());
      actions.add(action);
    } while (!action.equals(last));
    return actions;
  }

  /** The action of a call, and for a StatusNotification its status. */
  private static String label(Call call) {
    return call.action().equals("StatusNotification")
        ? call.action() + " " + call.payload().path("status").stringValue()
        : call.action();
  }

  private Call nextCall() throws InterruptedException {
    Call call = (Call) centralSystem.nextFrame(WAIT);
    lastCall = call;
    return call;
  }

  // Never on the test thread: a charge point that fails to stop would hang the build.
  private void run() {
    run(FaultPolicy.NONE);
  }

  private void run(FaultPolicy faults) {
    run(faults, 0);
  }

  private void run(FaultPolicy faults, int connectors) {
    run(
        new ChargePoint(
            CLIENT,
            centralSystem.url(),
            "CP-TEST",
            null,
            WAIT,
            QUICK_RECONNECT,
            faults,
            connectors));
  }

  private void run(ChargePoint chargePoint) {
    running =
        Thread.ofPlatform()
            .start(() -> {
              try {
                chargePoint.run();
              } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
              } catch (RuntimeException e) {
                failure.set(e);
              }
            });
  }
}
