package io.github.mihaelaaghirculesei.csms.billing.infrastructure;

import io.github.mihaelaaghirculesei.csms.billing.domain.ChargeDetailRecord;
import io.github.mihaelaaghirculesei.csms.billing.domain.ChargeDetailRecordRepository;
import io.github.mihaelaaghirculesei.csms.tariff.PricedSession;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Adds records with plain JDBC: a record is written once and never changes. */
@Repository
class JdbcChargeDetailRecordRepository implements ChargeDetailRecordRepository {

  // Two deliveries of the same event at the same moment both reach this insert: the key lets one
  // through and the other finds the row and stores nothing, see docs/adr/0022.
  private static final String INSERT_RECORD =
      """
      insert into charge_detail_record
          (transaction_id, station_id, connector_id, id_tag, started_at, stopped_at, energy_wh,
           tariff_id, currency, total_excl_vat_cents, vat_rate, vat_cents, total_incl_vat_cents,
           issued_at)
      values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
      on conflict (transaction_id) do nothing
      """;

  private static final String INSERT_LINE =
      """
      insert into cdr_cost_line (transaction_id, position, type, price, quantity, amount_cents)
      values (?, ?, ?, ?, ?, ?)
      """;

  private final JdbcClient jdbc;

  JdbcChargeDetailRecordRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional
  public boolean add(ChargeDetailRecord record) {
    int stored =
        jdbc.sql(INSERT_RECORD)
            .params(
                record.transactionId(),
                record.stationId(),
                record.connectorId(),
                record.idTag(),
                record.startedAt().atOffset(ZoneOffset.UTC),
                record.stoppedAt().atOffset(ZoneOffset.UTC),
                record.energy().wattHours(),
                record.tariffId(),
                record.totalExclVat().currency().getCurrencyCode(),
                record.totalExclVat().cents(),
                record.vatRate(),
                record.vat().cents(),
                record.totalInclVat().cents(),
                record.issuedAt().atOffset(ZoneOffset.UTC))
            .update();
    if (stored == 0) {
      return false;
    }
    List<PricedSession.Line> lines = record.lines();
    for (int position = 0; position < lines.size(); position++) {
      PricedSession.Line line = lines.get(position);
      jdbc.sql(INSERT_LINE)
          .params(
              record.transactionId(),
              position,
              line.type().name(),
              line.price(),
              line.quantity(),
              line.amount().cents())
          .update();
    }
    return true;
  }
}
