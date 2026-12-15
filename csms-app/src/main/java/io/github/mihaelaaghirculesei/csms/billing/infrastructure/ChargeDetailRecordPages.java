package io.github.mihaelaaghirculesei.csms.billing.infrastructure;

import io.github.mihaelaaghirculesei.csms.web.MoneyResponse;
import io.github.mihaelaaghirculesei.csms.web.PageQuery;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Reads pages of charge detail records for the API, newest first, see docs/adr/0028. A record has
 * the transaction id of its session, and those come from a sequence.
 */
@Component
class ChargeDetailRecordPages {

  private static final String FIRST_PAGE =
      """
      select transaction_id, station_id, connector_id, started_at, stopped_at, energy_wh,
             currency, total_incl_vat_cents, issued_at
      from charge_detail_record
      order by transaction_id desc limit ?
      """;

  private static final String NEXT_PAGE =
      """
      select transaction_id, station_id, connector_id, started_at, stopped_at, energy_wh,
             currency, total_incl_vat_cents, issued_at
      from charge_detail_record
      where transaction_id < ?
      order by transaction_id desc limit ?
      """;

  private final JdbcClient jdbc;

  ChargeDetailRecordPages(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  List<ChargeDetailRecordSummaryResponse> find(PageQuery query) {
    Integer before = query.afterAsInt();
    int limit = query.fetchLimit().max();
    JdbcClient.StatementSpec statement =
        before == null
            ? jdbc.sql(FIRST_PAGE).param(limit)
            : jdbc.sql(NEXT_PAGE).params(before, limit);
    return statement
        .query((row, rowNumber) ->
            new ChargeDetailRecordSummaryResponse(
                row.getInt("transaction_id"),
                row.getString("station_id"),
                row.getInt("connector_id"),
                row.getObject("started_at", OffsetDateTime.class).toInstant(),
                row.getObject("stopped_at", OffsetDateTime.class).toInstant(),
                row.getLong("energy_wh"),
                new MoneyResponse(row.getLong("total_incl_vat_cents"), row.getString("currency")),
                row.getObject("issued_at", OffsetDateTime.class).toInstant()))
        .list();
  }
}
