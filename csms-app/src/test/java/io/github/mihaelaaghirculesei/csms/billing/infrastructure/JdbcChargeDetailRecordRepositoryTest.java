package io.github.mihaelaaghirculesei.csms.billing.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.billing.domain.ChargeDetailRecord;
import io.github.mihaelaaghirculesei.csms.billing.domain.ChargeDetailRecordRepository;
import io.github.mihaelaaghirculesei.csms.shared.Energy;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import io.github.mihaelaaghirculesei.csms.tariff.PricedSession;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class JdbcChargeDetailRecordRepositoryTest {

  private static final Currency EUR = Currency.getInstance("EUR");
  // Far from the ids the database gives to sessions of other tests in the shared context.
  private static final AtomicInteger TRANSACTION_IDS = new AtomicInteger(900_000);

  @Autowired private ChargeDetailRecordRepository records;
  @Autowired private JdbcClient jdbc;

  @Test
  void storesTheRecordWithItsLinesInOrder() {
    int transactionId = TRANSACTION_IDS.incrementAndGet();

    assertThat(records.add(record(transactionId))).isTrue();

    assertThat(
            jdbc.sql(
                    """
                    select station_id, energy_wh, tariff_id, currency, total_excl_vat_cents,
                           vat_rate, vat_cents, total_incl_vat_cents
                    from charge_detail_record where transaction_id = ?
                    """)
                .param(transactionId)
                .query()
                .singleRow())
        .isEqualTo(
            Map.of(
                "station_id",
                "CP-CDR",
                "energy_wh",
                8_000L,
                "tariff_id",
                "DAY-NIGHT",
                "currency",
                "EUR",
                "total_excl_vat_cents",
                412L,
                "vat_rate",
                new BigDecimal("0.19"),
                "vat_cents",
                78L,
                "total_incl_vat_cents",
                490L));
    assertThat(
            jdbc.sql(
                    "select type || ' ' || price || ' x ' || quantity || ' = ' || amount_cents"
                        + " from cdr_cost_line where transaction_id = ? order by position")
                .param(transactionId)
                .query(String.class)
                .list())
        .containsExactly("ENERGY 0.39 x 8 = 312", "FLAT 1.00 x 1 = 100");
  }

  @Test
  void keepsTheFirstRecordOfATransaction() {
    int transactionId = TRANSACTION_IDS.incrementAndGet();
    records.add(record(transactionId));

    assertThat(records.add(record(transactionId))).isFalse();

    assertThat(
            jdbc.sql("select count(*) from cdr_cost_line where transaction_id = ?")
                .param(transactionId)
                .query(Integer.class)
                .single())
        .isEqualTo(2);
  }

  @Test
  void readsBackTheRecordItStoredWithItsLinesInOrder() {
    int transactionId = TRANSACTION_IDS.incrementAndGet();
    ChargeDetailRecord stored = record(transactionId);
    records.add(stored);

    assertThat(records.find(transactionId)).contains(stored);
  }

  @Test
  void findsNoRecordForATransactionWithoutOne() {
    assertThat(records.find(TRANSACTION_IDS.incrementAndGet())).isEmpty();
  }

  private static ChargeDetailRecord record(int transactionId) {
    return new ChargeDetailRecord(
        transactionId,
        "CP-CDR",
        1,
        "CDR-TAG",
        Instant.parse("2026-12-07T10:00:00Z"),
        Instant.parse("2026-12-07T11:00:00Z"),
        new Energy(8_000),
        "DAY-NIGHT",
        List.of(
            new PricedSession.Line(
                PricedSession.Type.ENERGY, new BigDecimal("0.39"), new BigDecimal("8"), euros(312)),
            new PricedSession.Line(
                PricedSession.Type.FLAT, new BigDecimal("1.00"), BigDecimal.ONE, euros(100))),
        euros(412),
        ChargeDetailRecord.GERMAN_VAT,
        euros(78),
        euros(490),
        Instant.parse("2026-12-07T11:00:01Z"));
  }

  private static Money euros(long cents) {
    return new Money(cents, EUR);
  }
}
