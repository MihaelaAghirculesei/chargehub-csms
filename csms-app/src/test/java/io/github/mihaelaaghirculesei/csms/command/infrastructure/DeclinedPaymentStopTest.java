package io.github.mihaelaaghirculesei.csms.command.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.ocpp.infrastructure.TestChargePoint;
import io.github.mihaelaaghirculesei.csms.payment.PaymentDeclined;
import io.github.mihaelaaghirculesei.csms.payment.infrastructure.FakePaymentGateway;
import io.github.mihaelaaghirculesei.ocpp.frame.Call;
import io.github.mihaelaaghirculesei.ocpp.frame.FrameCodec;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** From a card declined at the start of a session to the remote stop its charge point receives. */
// Each test uses its own station and tag: the database is shared with the other test classes. A
// failed stop is delivered again within a second, not after the default wait.
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "chargehub.events.redelivery.first-delay=500ms",
      "chargehub.events.redelivery.check-interval=200ms"
    })
@Import({TestcontainersConfiguration.class, FakePaymentGateway.class})
class DeclinedPaymentStopTest {

  private static final Duration WAIT = Duration.ofSeconds(10);

  @LocalServerPort private int port;
  @Autowired private FrameCodec codec;
  @Autowired private JdbcClient jdbc;
  @Autowired private ApplicationEventPublisher events;
  @Autowired private TransactionTemplate transactions;

  @Test
  void stopsTheSessionOfADeclinedCard() throws Exception {
    accept("DECLINED-STOP-1", FakePaymentGateway.DECLINED);
    try (TestChargePoint station = booted("DECLINED-STOP-1")) {
      int transactionId = start(station, "DECLINED-STOP-1");

      Call call = (Call) codec.decode(Objects.requireNonNull(station.nextFrame(WAIT)));
      assertThat(call.action()).isEqualTo("RemoteStopTransaction");
      assertThat(call.payload().path("transactionId").intValue()).isEqualTo(transactionId);
      station.send("[3,\"" + call.messageId() + "\",{\"status\":\"Accepted\"}]");

      await().atMost(WAIT).until(() -> "ACCEPTED".equals(command(transactionId).get("status")));
      assertThat(command(transactionId))
          .containsEntry("type", "REMOTE_STOP")
          .containsEntry("station_id", "DECLINED-STOP-1")
          .containsEntry("requested_by", DeclinedPaymentStop.REQUESTED_BY);
    }
  }

  @Test
  void letsTheSessionOfAHeldCardCharge() throws Exception {
    accept("DECLINED-STOP-2", "cus_held");
    try (TestChargePoint station = booted("DECLINED-STOP-2")) {
      int transactionId = start(station, "DECLINED-STOP-2");

      await().atMost(WAIT).until(() -> "AUTHORIZED".equals(payment(transactionId)));
      assertThat(commands(transactionId)).isZero();
    }
  }

  @Test
  void sendsNothingForASessionThatHasAlreadyStopped() throws Exception {
    try (TestChargePoint station = booted("DECLINED-STOP-3")) {
      int transactionId = start(station, "DECLINED-STOP-3");
      call(
          station,
          "\"StopTransaction\",{\"transactionId\":"
              + transactionId
              + ",\"meterStop\":9200,\"timestamp\":\"2026-12-18T09:00:00Z\"}");

      publish(new PaymentDeclined(transactionId, "DECLINED-STOP-3", "insufficient_funds"));

      await().atMost(WAIT).until(() -> outstanding(transactionId) == 0);
      assertThat(commands(transactionId)).isZero();
    }
  }

  /** Delivered again while the application runs, the stop reaches a station that came back. */
  @Test
  void sendsTheStopOnceTheStationIsConnectedAgain() throws Exception {
    int transactionId;
    try (TestChargePoint station = booted("DECLINED-STOP-4")) {
      transactionId = start(station, "DECLINED-STOP-4");
    }

    publish(new PaymentDeclined(transactionId, "DECLINED-STOP-4", "insufficient_funds"));
    await().atMost(WAIT).until(() -> failed(transactionId) == 1);
    assertThat(statuses(transactionId)).containsExactly("FAILED");

    try (TestChargePoint station = booted("DECLINED-STOP-4")) {
      Call call = (Call) codec.decode(Objects.requireNonNull(station.nextFrame(WAIT)));
      assertThat(call.action()).isEqualTo("RemoteStopTransaction");
      assertThat(call.payload().path("transactionId").intValue()).isEqualTo(transactionId);
      station.send("[3,\"" + call.messageId() + "\",{\"status\":\"Accepted\"}]");

      await().atMost(WAIT).until(() -> statuses(transactionId).contains("ACCEPTED"));
      assertThat(statuses(transactionId)).containsExactly("FAILED", "ACCEPTED");
      await().atMost(WAIT).until(() -> outstanding(transactionId) == 0);
    }
  }

  private void accept(String idTag, String customerId) {
    jdbc.sql("insert into id_tag (id_tag, status) values (?, 'ACCEPTED')").param(idTag).update();
    jdbc.sql(
            "insert into payment_method (id_tag, customer_id, payment_method_id)"
                + " values (?, ?, 'pm_card_visa')")
        .params(idTag, customerId)
        .update();
  }

  private void publish(PaymentDeclined declined) {
    transactions.executeWithoutResult(_ -> events.publishEvent(declined));
  }

  private Map<String, Object> command(int transactionId) {
    return jdbc.sql(
            "select type, station_id, status, requested_by from remote_command"
                + " where transaction_id = ?")
        .param(transactionId)
        .query()
        .singleRow();
  }

  private List<String> statuses(int transactionId) {
    return jdbc.sql(
            "select status from remote_command where transaction_id = ? order by requested_at")
        .param(transactionId)
        .query(String.class)
        .list();
  }

  private long commands(int transactionId) {
    return jdbc.sql("select count(*) from remote_command where transaction_id = ?")
        .param(transactionId)
        .query(Long.class)
        .single();
  }

  private String payment(int transactionId) {
    return jdbc.sql("select status from session_payment where transaction_id = ?")
        .param(transactionId)
        .query(String.class)
        .optional()
        .orElse("");
  }

  private long outstanding(int transactionId) {
    return publications(transactionId, "completion_date is null");
  }

  private long failed(int transactionId) {
    return publications(transactionId, "status = 'FAILED'");
  }

  private long publications(int transactionId, String condition) {
    return jdbc.sql(
            "select count(*) from event_publication where listener_id like '%DeclinedPaymentStop%'"
                + " and serialized_event like ? and "
                + condition)
        .param("%\"transactionId\":" + transactionId + ",%")
        .query(Long.class)
        .single();
  }

  private static int start(TestChargePoint station, String idTag) throws Exception {
    return call(
            station,
            "\"StartTransaction\",{\"connectorId\":1,\"idTag\":\""
                + idTag
                + "\",\"meterStart\":1200,\"timestamp\":\"2026-12-18T08:00:00Z\"}")
        .get("transactionId")
        .intValue();
  }

  private static JsonNode call(TestChargePoint station, String actionAndPayload) throws Exception {
    station.send("[2,\"" + UUID.randomUUID() + "\"," + actionAndPayload + "]");
    JsonNode frame = JsonMapper.shared().readTree(String.valueOf(station.nextFrame(WAIT)));
    assertThat(frame.get(0).intValue()).as("a CALLRESULT: %s", frame).isEqualTo(3);
    return frame.get(2);
  }

  private TestChargePoint booted(String stationId) throws Exception {
    TestChargePoint station = new TestChargePoint(port, stationId);
    station.send(
        "[2,\"boot\",\"BootNotification\",{\"chargePointVendor\":\"VendorX\","
            + "\"chargePointModel\":\"ModelY\"}]");
    assertThat(station.nextFrame(WAIT)).contains("Accepted");
    return station;
  }
}
