package io.github.mihaelaaghirculesei.csms.billing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mihaelaaghirculesei.csms.session.SessionCompleted;
import io.github.mihaelaaghirculesei.csms.session.StopReason;
import io.github.mihaelaaghirculesei.csms.shared.Energy;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import io.github.mihaelaaghirculesei.csms.tariff.PricedSession;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.Test;

class ChargeDetailRecordTest {

  private static final Currency EUR = Currency.getInstance("EUR");
  private static final Instant STARTED_AT = Instant.parse("2026-12-07T10:00:00Z");
  private static final Instant STOPPED_AT = Instant.parse("2026-12-07T11:00:00Z");
  private static final Instant ISSUED_AT = Instant.parse("2026-12-07T11:00:01Z");

  @Test
  void describesTheSessionAndItsPrice() {
    PricedSession price = price(line("0.39", "8", 312), line("1.00", "1", 100));

    ChargeDetailRecord record =
        ChargeDetailRecord.issue(
            session(1_200, 9_200), price, ChargeDetailRecord.GERMAN_VAT, ISSUED_AT);

    assertThat(record)
        .isEqualTo(
            new ChargeDetailRecord(
                7,
                "CP-1",
                1,
                "B4F62CEF",
                STARTED_AT,
                STOPPED_AT,
                new Energy(8_000),
                "DAY-NIGHT",
                price.lines(),
                euros(412),
                new BigDecimal("0.19"),
                euros(78),
                euros(490),
                ISSUED_AT));
  }

  /** On each line, 19% of 0.03 rounds to 0.01, and the two lines would make 0.02. */
  @Test
  void computesTheVatOnceOnTheTotal() {
    PricedSession price = price(line("0.03", "1", 3), line("0.03", "1", 3));

    ChargeDetailRecord record =
        ChargeDetailRecord.issue(session(0, 0), price, ChargeDetailRecord.GERMAN_VAT, ISSUED_AT);

    assertThat(record.vat()).isEqualTo(euros(1));
    assertThat(record.totalInclVat()).isEqualTo(euros(7));
  }

  @Test
  void roundsTheVatHalfUp() {
    // 19% of 0.50 is 0.095.
    ChargeDetailRecord record =
        ChargeDetailRecord.issue(
            session(0, 0), price(line("0.50", "1", 50)), ChargeDetailRecord.GERMAN_VAT, ISSUED_AT);

    assertThat(record.vat()).isEqualTo(euros(10));
  }

  @Test
  void countsNoEnergyWhenTheRegisterWentDown() {
    ChargeDetailRecord record =
        ChargeDetailRecord.issue(
            session(9_200, 1_200), price(), ChargeDetailRecord.GERMAN_VAT, ISSUED_AT);

    assertThat(record.energy()).isEqualTo(Energy.ZERO);
    assertThat(record.totalInclVat()).isEqualTo(euros(0));
  }

  @Test
  void refusesTotalsThatDoNotAddUp() {
    assertThatThrownBy(() ->
            new ChargeDetailRecord(
                7,
                "CP-1",
                1,
                "B4F62CEF",
                STARTED_AT,
                STOPPED_AT,
                Energy.ZERO,
                "DAY-NIGHT",
                List.of(),
                euros(100),
                ChargeDetailRecord.GERMAN_VAT,
                euros(19),
                euros(120),
                ISSUED_AT))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static SessionCompleted session(long meterStart, long meterStop) {
    return new SessionCompleted(
        7,
        "CP-1",
        1,
        "B4F62CEF",
        true,
        meterStart,
        meterStop,
        STARTED_AT,
        STOPPED_AT,
        StopReason.LOCAL,
        List.of());
  }

  private static PricedSession price(PricedSession.Line... lines) {
    Money total =
        List.of(lines).stream().map(PricedSession.Line::amount).reduce(euros(0), Money::plus);
    return new PricedSession("DAY-NIGHT", List.of(lines), total);
  }

  private static PricedSession.Line line(String price, String quantity, long cents) {
    return new PricedSession.Line(
        PricedSession.Type.ENERGY, new BigDecimal(price), new BigDecimal(quantity), euros(cents));
  }

  private static Money euros(long cents) {
    return new Money(cents, EUR);
  }
}
