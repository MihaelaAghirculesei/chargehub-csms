package io.github.mihaelaaghirculesei.csms.billing.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.mihaelaaghirculesei.csms.CsmsApplication;
import io.github.mihaelaaghirculesei.csms.StripeMock;
import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.billing.ChargeDetailRecordIssued;
import io.github.mihaelaaghirculesei.csms.session.RegisterReading;
import io.github.mihaelaaghirculesei.csms.session.SessionCompleted;
import io.github.mihaelaaghirculesei.csms.session.StopReason;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** From a completed session, through the event publication registry, to its record. */
@SpringBootTest
@Import({TestcontainersConfiguration.class, ChargeDetailRecordIssuerTest.IssuedRecords.class})
class ChargeDetailRecordIssuerTest {

  private static final Duration WAIT = Duration.ofSeconds(10);
  private static final Instant STARTED_AT = Instant.parse("2026-12-07T10:00:00Z");
  private static final Instant STOPPED_AT = Instant.parse("2026-12-07T11:00:00Z");
  // Far from the ids the database gives to sessions of other tests in the shared context.
  private static final AtomicInteger TRANSACTION_IDS = new AtomicInteger(910_000);

  @Autowired private ApplicationEventPublisher events;
  @Autowired private TransactionTemplate transactions;
  @Autowired private JdbcClient jdbc;

  @Test
  void issuesTheRecordOfAnAcceptedSession() {
    SessionCompleted session = completed("CP-BILL-OK", true);
    insertTariff("CP-BILL-OK");

    publish(session);

    await().atMost(WAIT).until(() -> recordsOf(session) == 1);
    // 8 kWh at 0.39 and a fee of 1.00: 4.12 without VAT, 0.78 of VAT.
    assertThat(
            jdbc.sql(
                    "select total_excl_vat_cents, vat_cents, total_incl_vat_cents"
                        + " from charge_detail_record where transaction_id = ?")
                .param(session.transactionId())
                .query()
                .singleRow())
        .isEqualTo(
            Map.of("total_excl_vat_cents", 412L, "vat_cents", 78L, "total_incl_vat_cents", 490L));
    // Told after the commit, so a moment after the record can be read.
    await().atMost(WAIT).until(() -> !IssuedRecords.of(session).isEmpty());
    assertThat(IssuedRecords.of(session))
        .singleElement()
        .extracting(ChargeDetailRecordIssued::totalInclVat)
        .isEqualTo(new Money(490, Currency.getInstance("EUR")));
  }

  @Test
  void issuesNoRecordForARefusedSession() {
    SessionCompleted session = completed("CP-BILL-REFUSED", false);
    insertTariff("CP-BILL-REFUSED");

    publish(session);

    await().atMost(WAIT).until(() -> outstanding(session) == 0);
    assertThat(recordsOf(session)).isZero();
    assertThat(IssuedRecords.of(session)).isEmpty();
  }

  /**
   * Delivered again after the first delivery completed. Two deliveries at the same moment are left
   * to the key of the table, see JdbcChargeDetailRecordRepositoryTest.
   */
  @Test
  void issuesOneRecordForAnEventDeliveredTwice() {
    SessionCompleted session = completed("CP-BILL-TWICE", true);
    insertTariff("CP-BILL-TWICE");

    publish(session);
    await().atMost(WAIT).until(() -> recordsOf(session) == 1);
    publish(session);

    await().atMost(WAIT).until(() -> outstanding(session) == 0);
    assertThat(recordsOf(session)).isOne();
    assertThat(IssuedRecords.of(session)).hasSize(1);
  }

  @Test
  void issuesTheRecordAtTheNextStartOnceATariffIsInForce() {
    SessionCompleted session = completed("CP-BILL-LATE", true);

    publish(session);

    await().atMost(WAIT).until(() -> failed(session) == 1);
    assertThat(recordsOf(session)).isZero();

    insertTariff("CP-BILL-LATE");
    try (ConfigurableApplicationContext restarted = restart()) {
      await().atMost(WAIT).until(() -> recordsOf(session) == 1);
    }
    assertThat(outstanding(session)).isZero();
  }

  private void publish(SessionCompleted session) {
    transactions.executeWithoutResult(status -> events.publishEvent(session));
  }

  private static SessionCompleted completed(String stationId, boolean authorized) {
    return new SessionCompleted(
        TRANSACTION_IDS.incrementAndGet(),
        stationId,
        1,
        "BILL-TAG",
        authorized,
        1_200,
        9_200,
        STARTED_AT,
        STOPPED_AT,
        StopReason.LOCAL,
        List.of(new RegisterReading(STARTED_AT.plusSeconds(1_800), 5_000)));
  }

  /** A tariff of the station alone, so no other test is priced with it. */
  private void insertTariff(String stationId) {
    jdbc.sql(
            """
            insert into tariff (id, station_id, currency, time_zone, valid_from)
            values (:station, :station, 'EUR', 'Europe/Berlin', '2026-01-01T00:00:00Z');
            insert into tariff_element (tariff_id, position) values (:station, 0);
            insert into price_component (tariff_id, element_position, type, price)
            values (:station, 0, 'ENERGY', 0.39), (:station, 0, 'FLAT', 1.00);
            """)
        .param("station", stationId)
        .update();
  }

  private long recordsOf(SessionCompleted session) {
    return jdbc.sql("select count(*) from charge_detail_record where transaction_id = ?")
        .param(session.transactionId())
        .query(Long.class)
        .single();
  }

  private long outstanding(SessionCompleted session) {
    return publications(session, "completion_date is null");
  }

  private long failed(SessionCompleted session) {
    return publications(session, "status = 'FAILED'");
  }

  private long publications(SessionCompleted session, String condition) {
    return jdbc.sql(
            "select count(*) from event_publication where serialized_event like ? and " + condition)
        .param("%\"stationId\":\"" + session.stationId() + "\"%")
        .query(Long.class)
        .single();
  }

  /** A second instance of the application on the same database, as after a crash. */
  private static ConfigurableApplicationContext restart() {
    PostgreSQLContainer postgres = TestcontainersConfiguration.postgres();
    return new SpringApplicationBuilder(CsmsApplication.class)
        .properties(
            "spring.datasource.url=" + postgres.getJdbcUrl(),
            "spring.datasource.username=" + postgres.getUsername(),
            "spring.datasource.password=" + postgres.getPassword(),
            "server.port=0")
        .properties(StripeMock.properties())
        .run();
  }

  /** The records whose event was published and committed, as a listener of another module sees. */
  @TestConfiguration(proxyBeanMethods = false)
  static class IssuedRecords {

    private static final Queue<ChargeDetailRecordIssued> ISSUED = new ConcurrentLinkedQueue<>();

    static List<ChargeDetailRecordIssued> of(SessionCompleted session) {
      return ISSUED.stream()
          .filter(issued -> issued.transactionId() == session.transactionId())
          .toList();
    }

    @TransactionalEventListener
    void on(ChargeDetailRecordIssued issued) {
      ISSUED.add(issued);
    }
  }
}
