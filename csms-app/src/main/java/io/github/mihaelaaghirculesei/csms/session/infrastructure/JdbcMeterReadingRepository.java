package io.github.mihaelaaghirculesei.csms.session.infrastructure;

import io.github.mihaelaaghirculesei.csms.session.RegisterReading;
import io.github.mihaelaaghirculesei.csms.session.domain.MeterReading;
import io.github.mihaelaaghirculesei.csms.session.domain.MeterReadingRepository;
import io.github.mihaelaaghirculesei.csms.session.domain.RegisterDrop;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Adds readings with plain JDBC. They have no life cycle for JPA to manage, and Hibernate cannot
 * batch inserts into a table whose key the database generates.
 */
@Repository
class JdbcMeterReadingRepository implements MeterReadingRepository {

  // One statement for all readings of a message: unnest turns the arrays back into rows, so the
  // insert is one round trip whatever the number of readings, and it is atomic on its own.
  // A reading already stored is skipped, so a resent message changes nothing, see docs/adr/0016.
  // Times travel as ISO-8601 text, which PostgreSQL reads as UTC instants without driver support
  // for arrays of dates.
  private static final String INSERT =
      """
      insert into meter_value
          (transaction_id, sampled_at, received_at, value, measurand, unit, phase, context,
           location, format)
      select ?, r.*
      from unnest(?::timestamptz[], ?::timestamptz[], ?::text[], ?::text[], ?::text[],
                  ?::text[], ?::text[], ?::text[], ?::text[]) as r
      on conflict (transaction_id, sampled_at, measurand, phase, location, context) do nothing
      returning id
      """;

  // A separate statement: the rows an insert adds are not visible to the rest of its statement.
  private static final String DROPS =
      """
      select sampled_at, phase, energy_wh, previous_wh from energy_register_reading
      where transaction_id = ? and went_back and (id = any(?) or previous_id = any(?))
      order by sampled_at, id
      """;

  // Meter start and meter stop count the whole connector at its outlet, so only readings of that
  // register continue them. Two readings at the same time differ only in context, such as a
  // periodic sample taken at the stop: the first one stored is kept.
  private static final String REGISTER =
      """
      select distinct on (sampled_at) sampled_at, floor(energy_wh)::bigint as energy_wh
      from energy_register_reading
      where transaction_id = ? and phase is null and location = 'Outlet'
      order by sampled_at, id
      """;

  // The last row of REGISTER: the same readings, and the first one stored at the latest time.
  private static final String LATEST_REGISTER =
      """
      select sampled_at, floor(energy_wh)::bigint as energy_wh
      from energy_register_reading
      where transaction_id = ? and phase is null and location = 'Outlet'
      order by sampled_at desc, id
      limit 1
      """;

  private final JdbcClient jdbc;

  JdbcMeterReadingRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public List<RegisterDrop> addAll(int transactionId, List<MeterReading> readings) {
    if (readings.isEmpty()) {
      return List.of();
    }
    Long[] stored =
        jdbc.sql(INSERT)
            .params(
                transactionId,
                column(readings, reading -> reading.sampledAt().toString()),
                column(readings, reading -> reading.receivedAt().toString()),
                column(readings, MeterReading::value),
                column(readings, MeterReading::measurand),
                column(readings, MeterReading::unit),
                column(readings, MeterReading::phase),
                column(readings, MeterReading::context),
                column(readings, MeterReading::location),
                column(readings, MeterReading::format))
            .query(Long.class)
            .list()
            .toArray(Long[]::new);
    if (stored.length == 0) {
      return List.of();
    }
    return jdbc.sql(DROPS)
        .params(transactionId, stored, stored)
        .query((row, rowNumber) ->
            new RegisterDrop(
                row.getObject("sampled_at", OffsetDateTime.class).toInstant(),
                row.getString("phase"),
                row.getBigDecimal("energy_wh"),
                row.getBigDecimal("previous_wh")))
        .list();
  }

  @Override
  public List<RegisterReading> registerReadings(int transactionId) {
    return jdbc.sql(REGISTER)
        .param(transactionId)
        .query(JdbcMeterReadingRepository::registerReading)
        .list();
  }

  @Override
  public Optional<RegisterReading> latestRegisterReading(int transactionId) {
    return jdbc.sql(LATEST_REGISTER)
        .param(transactionId)
        .query(JdbcMeterReadingRepository::registerReading)
        .optional();
  }

  private static RegisterReading registerReading(ResultSet row, int rowNumber) throws SQLException {
    return new RegisterReading(
        row.getObject("sampled_at", OffsetDateTime.class).toInstant(), row.getLong("energy_wh"));
  }

  private static String[] column(
      List<MeterReading> readings, Function<MeterReading, @Nullable String> field) {
    return readings.stream().map(field).toArray(String[]::new);
  }
}
