package io.github.mihaelaaghirculesei.csms.billing.infrastructure;

import io.github.mihaelaaghirculesei.csms.billing.domain.ChargeDetailRecord;
import io.github.mihaelaaghirculesei.csms.billing.domain.ChargeDetailRecordRepository;
import io.github.mihaelaaghirculesei.csms.shared.Energy;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import io.github.mihaelaaghirculesei.csms.tariff.PricedSession;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Keeps records with plain JDBC: a record is written once and never changes. */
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

  private static final String SELECT_RECORD =
      """
      select transaction_id, station_id, connector_id, id_tag, started_at, stopped_at, energy_wh,
             tariff_id, currency, total_excl_vat_cents, vat_rate, vat_cents, total_incl_vat_cents,
             issued_at
      from charge_detail_record where transaction_id = ?
      """;

  private static final String SELECT_LINES =
      """
      select type, price, quantity, amount_cents
      from cdr_cost_line where transaction_id = ? order by position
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

  @Override
  @Transactional(readOnly = true)
  public Optional<ChargeDetailRecord> find(int transactionId) {
    return jdbc.sql(SELECT_RECORD)
        .param(transactionId)
        .query((row, rowNumber) -> {
          Currency currency = Currency.getInstance(row.getString("currency"));
          List<PricedSession.Line> lines =
              jdbc.sql(SELECT_LINES)
                  .param(transactionId)
                  .query((line, lineNumber) ->
                      new PricedSession.Line(
                          PricedSession.Type.valueOf(line.getString("type")),
                          line.getBigDecimal("price"),
                          line.getBigDecimal("quantity"),
                          new Money(line.getLong("amount_cents"), currency)))
                  .list();
          return new ChargeDetailRecord(
              row.getInt("transaction_id"),
              row.getString("station_id"),
              row.getInt("connector_id"),
              row.getString("id_tag"),
              instant(row, "started_at"),
              instant(row, "stopped_at"),
              new Energy(row.getLong("energy_wh")),
              row.getString("tariff_id"),
              lines,
              new Money(row.getLong("total_excl_vat_cents"), currency),
              row.getBigDecimal("vat_rate"),
              new Money(row.getLong("vat_cents"), currency),
              new Money(row.getLong("total_incl_vat_cents"), currency),
              instant(row, "issued_at"));
        })
        .optional();
  }

  private static Instant instant(ResultSet row, String column) throws SQLException {
    return row.getObject(column, OffsetDateTime.class).toInstant();
  }
}
