package io.github.mihaelaaghirculesei.csms.billing.domain;

import io.github.mihaelaaghirculesei.csms.session.SessionCompleted;
import io.github.mihaelaaghirculesei.csms.shared.Energy;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import io.github.mihaelaaghirculesei.csms.tariff.PricedSession;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * The bill of one completed session, modelled on the CDR of OCPI 2.2.1 (docs/adr/0023). It is
 * issued once and never changed.
 *
 * @param energy what the session delivered, none when its register went down
 * @param tariffId the tariff the session was priced with
 * @param lines one per price, as the tariff priced the session
 * @param vatRate the rate in force when the record was issued, 0.19 for 19%
 * @param vat computed once on the total without VAT
 */
public record ChargeDetailRecord(
    int transactionId,
    String stationId,
    int connectorId,
    String idTag,
    Instant startedAt,
    Instant stoppedAt,
    Energy energy,
    String tariffId,
    List<PricedSession.Line> lines,
    Money totalExclVat,
    BigDecimal vatRate,
    Money vat,
    Money totalInclVat,
    Instant issuedAt) {

  /** The standard rate of VAT in Germany. */
  public static final BigDecimal GERMAN_VAT = new BigDecimal("0.19");

  public ChargeDetailRecord {
    lines = List.copyOf(lines);
    if (vatRate.signum() < 0) {
      throw new IllegalArgumentException("A VAT rate cannot be negative, got " + vatRate);
    }
    if (!totalExclVat.plus(vat).equals(totalInclVat)) {
      throw new IllegalArgumentException(
          "Transaction "
              + transactionId
              + ": "
              + totalExclVat
              + " plus "
              + vat
              + " is not "
              + totalInclVat);
    }
  }

  /**
   * The record of a priced session. VAT is computed on the total and rounded once, so it is always
   * the rate of the total and never a sum of rounded parts.
   */
  public static ChargeDetailRecord issue(
      SessionCompleted session, PricedSession price, BigDecimal vatRate, Instant issuedAt) {
    Money vat = Money.round(price.total().amount().multiply(vatRate), price.total().currency());
    return new ChargeDetailRecord(
        session.transactionId(),
        session.stationId(),
        session.connectorId(),
        session.idTag(),
        session.startedAt(),
        session.stoppedAt(),
        new Energy(Math.max(0, session.meterStop() - session.meterStart())),
        price.tariffId(),
        price.lines(),
        price.total(),
        vatRate,
        vat,
        price.total().plus(vat),
        issuedAt);
  }
}
