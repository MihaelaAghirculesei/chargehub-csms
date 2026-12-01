package io.github.mihaelaaghirculesei.csms.tariff.infrastructure;

import io.github.mihaelaaghirculesei.csms.tariff.domain.PriceComponent;
import io.github.mihaelaaghirculesei.csms.tariff.domain.Restrictions;
import io.github.mihaelaaghirculesei.csms.tariff.domain.Tariff;
import io.github.mihaelaaghirculesei.csms.tariff.domain.TariffElement;
import io.github.mihaelaaghirculesei.csms.tariff.domain.TariffRepository;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads tariffs with plain JDBC. A tariff is only read here, whole, and JPA would need an entity
 * for each of its three tables to give back one record.
 */
@Repository
class JdbcTariffRepository implements TariffRepository {

  // The exclusion constraint leaves at most one tariff of the station and one default one in force
  // at a moment, so the order only puts the station's own one first.
  private static final String IN_FORCE =
      """
      select id, currency, time_zone, valid_from, valid_until from tariff
      where (station_id = :station or station_id is null)
        and valid_from <= :moment and (valid_until is null or :moment < valid_until)
      order by station_id nulls last
      limit 1
      """;

  private static final String ELEMENTS =
      """
      select e.position, e.start_time, e.end_time, e.days_of_week, c.type, c.price
      from tariff_element e
      left join price_component c
          on c.tariff_id = e.tariff_id and c.element_position = e.position
      where e.tariff_id = ?
      order by e.position, c.type
      """;

  private final JdbcClient jdbc;

  JdbcTariffRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<Tariff> findInForce(String stationId, Instant moment) {
    return jdbc.sql(IN_FORCE)
        .param("station", stationId)
        .param("moment", moment.atOffset(ZoneOffset.UTC))
        .query(this::header)
        .optional()
        .map(this::withElements);
  }

  private Header header(ResultSet row, int rowNumber) throws SQLException {
    OffsetDateTime validUntil = row.getObject("valid_until", OffsetDateTime.class);
    return new Header(
        row.getString("id"),
        Currency.getInstance(row.getString("currency")),
        ZoneId.of(row.getString("time_zone")),
        row.getObject("valid_from", OffsetDateTime.class).toInstant(),
        validUntil == null ? null : validUntil.toInstant());
  }

  private Tariff withElements(Header header) {
    // One row per price; an element without any comes back once, with no price, and is refused.
    Map<Integer, ElementRows> byPosition = new LinkedHashMap<>();
    jdbc.sql(ELEMENTS)
        .param(header.id())
        .query(row -> {
          ElementRows element =
              byPosition.computeIfAbsent(
                  row.getInt("position"),
                  ignored -> new ElementRows(restrictions(row), new ArrayList<>()));
          String type = row.getString("type");
          if (type != null) {
            element
                .prices()
                .add(
                    new PriceComponent(
                        PriceComponent.Type.valueOf(type), row.getBigDecimal("price")));
          }
        });
    List<TariffElement> elements =
        byPosition.values().stream()
            .map(element -> new TariffElement(element.prices(), element.restrictions()))
            .toList();
    return new Tariff(
        header.id(),
        header.currency(),
        header.zone(),
        header.validFrom(),
        header.validUntil(),
        elements);
  }

  private static Restrictions restrictions(ResultSet row) {
    try {
      return new Restrictions(
          row.getObject("start_time", LocalTime.class),
          row.getObject("end_time", LocalTime.class),
          daysOfWeek(row.getArray("days_of_week")));
    } catch (SQLException e) {
      throw new IllegalStateException("Cannot read a tariff element", e);
    }
  }

  private static Set<DayOfWeek> daysOfWeek(Array days) throws SQLException {
    return Arrays.stream((String[]) days.getArray())
        .map(DayOfWeek::valueOf)
        .collect(Collectors.toUnmodifiableSet());
  }

  private record ElementRows(Restrictions restrictions, List<PriceComponent> prices) {}

  private record Header(
      String id, Currency currency, ZoneId zone, Instant validFrom, @Nullable Instant validUntil) {}
}
