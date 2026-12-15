package io.github.mihaelaaghirculesei.csms.billing.infrastructure;

import io.github.mihaelaaghirculesei.csms.billing.domain.ChargeDetailRecord;
import io.github.mihaelaaghirculesei.csms.tariff.PricedSession;
import io.github.mihaelaaghirculesei.csms.web.MoneyResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * The bill of one session, after the CDR of OCPI 2.2.1 (docs/adr/0023). Its id is the transaction
 * id of the session. Decimals that are not money are strings, so they stay exact in any client.
 */
public record ChargeDetailRecordResponse(
    int id,
    String stationId,
    int connectorId,
    String idTag,
    Instant startedAt,
    Instant stoppedAt,
    @Schema(description = "None when the energy register of the session went down") long energyWh,
    String tariffId,
    List<CostLineResponse> lines,
    MoneyResponse totalExclVat,
    @Schema(description = "Exact decimal, 0.19 for 19%", example = "0.19") String vatRate,
    MoneyResponse vat,
    MoneyResponse totalInclVat,
    Instant issuedAt) {

  static ChargeDetailRecordResponse of(ChargeDetailRecord record) {
    return new ChargeDetailRecordResponse(
        record.transactionId(),
        record.stationId(),
        record.connectorId(),
        record.idTag(),
        record.startedAt(),
        record.stoppedAt(),
        record.energy().wattHours(),
        record.tariffId(),
        record.lines().stream().map(CostLineResponse::of).toList(),
        MoneyResponse.of(record.totalExclVat()),
        record.vatRate().toPlainString(),
        MoneyResponse.of(record.vat()),
        MoneyResponse.of(record.totalInclVat()),
        record.issuedAt());
  }

  /** All the session got at one price, without VAT. */
  public record CostLineResponse(
      PricedSession.Type type,
      @Schema(description = "Exact decimal per kWh, per hour or per session", example = "0.39")
          String price,
      @Schema(description = "Exact decimal: kWh for energy, hours for time, 1 for a flat fee")
          String quantity,
      @Schema(description = "The price times the quantity, rounded to the minor unit once")
          MoneyResponse amount) {

    static CostLineResponse of(PricedSession.Line line) {
      return new CostLineResponse(
          line.type(),
          line.price().toPlainString(),
          line.quantity().toPlainString(),
          MoneyResponse.of(line.amount()));
    }
  }
}
