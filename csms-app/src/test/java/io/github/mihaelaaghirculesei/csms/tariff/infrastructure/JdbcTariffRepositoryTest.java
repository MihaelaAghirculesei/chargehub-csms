package io.github.mihaelaaghirculesei.csms.tariff.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.tariff.domain.PriceComponent;
import io.github.mihaelaaghirculesei.csms.tariff.domain.Restrictions;
import io.github.mihaelaaghirculesei.csms.tariff.domain.Tariff;
import io.github.mihaelaaghirculesei.csms.tariff.domain.TariffElement;
import io.github.mihaelaaghirculesei.csms.tariff.domain.TariffRepository;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class JdbcTariffRepositoryTest {

  private static final Instant JANUARY = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant JUNE = Instant.parse("2026-06-01T00:00:00Z");
  private static final Instant DECEMBER = Instant.parse("2026-12-01T00:00:00Z");

  @Autowired private TariffRepository tariffs;
  @Autowired private JdbcClient jdbc;

  // The container is shared with every other test, and only one default tariff can be in force.
  @AfterEach
  void removeTheTariffs() {
    jdbc.sql("delete from tariff").update();
  }

  @Test
  void readsEveryPartOfATariff() {
    jdbc.sql(
            """
            insert into tariff (id, station_id, currency, time_zone, valid_from, valid_until)
            values ('FULL', 'CP-FULL', 'EUR', 'Europe/Berlin', ?, ?)
            """)
        .params(JANUARY.atOffset(ZoneOffset.UTC), DECEMBER.atOffset(ZoneOffset.UTC))
        .update();
    jdbc.sql(
            """
            insert into tariff_element (tariff_id, position, start_time, end_time, days_of_week)
            values ('FULL', 0, '22:00', '06:00', '{SATURDAY,SUNDAY}'),
                   ('FULL', 1, null, null, '{}')
            """)
        .update();
    jdbc.sql(
            """
            insert into price_component (tariff_id, element_position, type, price)
            values ('FULL', 0, 'ENERGY', 0.29),
                   ('FULL', 1, 'ENERGY', 0.39), ('FULL', 1, 'TIME', 1.2), ('FULL', 1, 'FLAT', 1)
            """)
        .update();

    assertThat(tariffs.findInForce("CP-FULL", JUNE))
        .contains(
            new Tariff(
                "FULL",
                Currency.getInstance("EUR"),
                ZoneId.of("Europe/Berlin"),
                JANUARY,
                DECEMBER,
                List.of(
                    new TariffElement(
                        List.of(price(PriceComponent.Type.ENERGY, "0.29")),
                        new Restrictions(
                            LocalTime.of(22, 0),
                            LocalTime.of(6, 0),
                            Set.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY))),
                    new TariffElement(
                        List.of(
                            price(PriceComponent.Type.ENERGY, "0.39"),
                            price(PriceComponent.Type.FLAT, "1"),
                            price(PriceComponent.Type.TIME, "1.2")),
                        Restrictions.NONE))));
  }

  @Test
  void prefersTheStationsOwnTariffToTheDefaultOne() {
    tariff("DEFAULT", null, JANUARY, null);
    tariff("OWN", "CP-OWN", JANUARY, null);

    assertThat(idInForce("CP-OWN", JUNE)).contains("OWN");
  }

  @Test
  void fallsBackToTheDefaultTariff() {
    tariff("DEFAULT", null, JANUARY, null);
    tariff("OTHER", "CP-OTHER", JANUARY, null);

    assertThat(idInForce("CP-WITHOUT", JUNE)).contains("DEFAULT");
  }

  @Test
  void fallsBackToTheDefaultTariffOutsideTheStationsOwnPeriod() {
    tariff("DEFAULT", null, JANUARY, null);
    tariff("SUMMER", "CP-SUMMER", JUNE, DECEMBER);

    assertThat(idInForce("CP-SUMMER", JANUARY)).contains("DEFAULT");
    assertThat(idInForce("CP-SUMMER", DECEMBER)).contains("DEFAULT");
  }

  @Test
  void keepsTheTariffInForceWhenTheSessionStarted() {
    tariff("OLD", null, JANUARY, JUNE);
    tariff("NEW", null, JUNE, null);

    assertThat(idInForce("CP-ANY", JUNE.minusNanos(1000))).contains("OLD");
    assertThat(idInForce("CP-ANY", JUNE)).contains("NEW");
  }

  @Test
  void findsNothingWhenNoTariffIsInForce() {
    tariff("LATER", null, JUNE, null);

    assertThat(tariffs.findInForce("CP-ANY", JANUARY)).isEmpty();
  }

  @Test
  void refusesTwoTariffsOfAStationInForceAtOnce() {
    tariff("FIRST", "CP-TWICE", JANUARY, DECEMBER);

    assertThatThrownBy(() -> tariff("SECOND", "CP-TWICE", JUNE, null))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void refusesTwoDefaultTariffsInForceAtOnce() {
    tariff("FIRST", null, JANUARY, null);

    assertThatThrownBy(() -> tariff("SECOND", null, JUNE, DECEMBER))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  private Optional<String> idInForce(String stationId, Instant moment) {
    return tariffs.findInForce(stationId, moment).map(Tariff::id);
  }

  private void tariff(
      String id, @Nullable String stationId, Instant validFrom, @Nullable Instant validUntil) {
    jdbc.sql(
            """
            insert into tariff (id, station_id, currency, time_zone, valid_from, valid_until)
            values (?, ?, 'EUR', 'Europe/Berlin', ?, ?)
            """)
        .params(
            id,
            stationId,
            validFrom.atOffset(ZoneOffset.UTC),
            validUntil == null ? null : validUntil.atOffset(ZoneOffset.UTC))
        .update();
    jdbc.sql("insert into tariff_element (tariff_id, position) values (?, 0)").param(id).update();
    jdbc.sql(
            """
            insert into price_component (tariff_id, element_position, type, price)
            values (?, 0, 'ENERGY', 0.30)
            """)
        .param(id)
        .update();
  }

  private static PriceComponent price(PriceComponent.Type type, String price) {
    return new PriceComponent(type, new BigDecimal(price));
  }
}
