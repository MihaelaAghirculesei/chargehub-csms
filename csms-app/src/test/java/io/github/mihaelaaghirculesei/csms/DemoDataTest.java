package io.github.mihaelaaghirculesei.csms;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mihaelaaghirculesei.csms.tariff.domain.EnergyCurve;
import io.github.mihaelaaghirculesei.csms.tariff.domain.Tariff;
import io.github.mihaelaaghirculesei.csms.tariff.domain.TariffRepository;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = "CHARGEHUB_DEMO_CHARGE_POINT_PASSWORD=" + DemoDataTest.PASSWORD)
@ActiveProfiles("demo")
@Import(StripeMock.class)
class DemoDataTest {

  static final String PASSWORD = "password-of-the-demo";

  @Autowired private JdbcClient jdbc;
  @Autowired private Flyway flyway;
  @Autowired private TariffRepository tariffs;

  @Test
  void addsAnAcceptedTagForEachSimulatedChargePoint() {
    List<String> tags =
        jdbc.sql("select id_tag from id_tag where status = 'ACCEPTED' order by id_tag")
            .query(String.class)
            .list();

    assertThat(tags).hasSize(100).startsWith("DEMO-0001").endsWith("DEMO-0100");
  }

  /** Hashed by PostgreSQL, checked with the encoder the central system uses. */
  @Test
  void givesEachSimulatedChargePointThePasswordOfTheDemo() {
    Map<String, String> hashes = new HashMap<>();
    jdbc.sql("select charge_point_id, password_hash from charge_point_credential")
        .query(row -> {
          hashes.put(row.getString("charge_point_id"), row.getString("password_hash"));
        });

    PasswordEncoder encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
    assertThat(hashes).hasSize(100).containsKeys("SIM-0001", "SIM-0100");
    hashes.forEach((id, hash) ->
        assertThat(encoder.matches(PASSWORD, hash)).as("the password of %s", id).isTrue());
  }

  @Test
  void linksMostDemoTagsToACardThatIsAuthorizedAndAFewToOneThatIsDeclined() {
    assertThat(
            jdbc.sql(
                    """
                    select m.payment_method_id || '=' || count(*) from id_tag t
                    join payment_method m using (id_tag)
                    group by m.payment_method_id
                    order by m.payment_method_id
                    """)
                .query(String.class)
                .list())
        .containsExactly("pm_card_chargeDeclined=10", "pm_card_visa=90");
  }

  @AfterEach
  void restoreTheDemoCards() {
    jdbc.sql(
            """
            update payment_method
            set customer_id = 'cus_demo0007', payment_method_id = 'pm_card_visa'
            where id_tag = 'DEMO-0007'
            """)
        .update();
    jdbc.sql(
            "update payment_method set payment_method_id = 'pm_card_visa' where id_tag = 'DEMO-0095'")
        .update();
    flyway.migrate();
  }

  @Test
  void givesADemoTagTodaysCardButKeepsACardSetForAnotherCustomer() {
    jdbc.sql(
            "update payment_method set payment_method_id = 'pm_card_visa' where id_tag = 'DEMO-0095'")
        .update();
    jdbc.sql(
            """
            update payment_method
            set customer_id = 'cus_real', payment_method_id = 'pm_real'
            where id_tag = 'DEMO-0007'
            """)
        .update();

    flyway.migrate();

    assertThat(card("DEMO-0095")).isEqualTo("pm_card_chargeDeclined");
    assertThat(card("DEMO-0007")).isEqualTo("pm_real");
  }

  private String card(String idTag) {
    return jdbc.sql("select payment_method_id from payment_method where id_tag = :idTag")
        .param("idTag", idTag)
        .query(String.class)
        .single();
  }

  @Test
  void addsADefaultTariffWithCheaperEnergyAtNight() {
    // 23:00 and 13:00 in Berlin, an hour of 10 kWh each: 2.90 or 3.90 for energy, plus 1.00.
    Instant night = Instant.parse("2026-12-01T22:00:00Z");
    Instant day = Instant.parse("2026-12-01T12:00:00Z");

    assertThat(centsForTenKilowattHours("SIM-0001", night)).isEqualTo(390);
    assertThat(centsForTenKilowattHours("SIM-0100", day)).isEqualTo(490);
  }

  @AfterEach
  void acceptTheBlockedTagAgain() {
    jdbc.sql("update id_tag set status = 'ACCEPTED' where id_tag = 'DEMO-0042'").update();
  }

  @Test
  void changesNothingWhenItRunsAgain() {
    jdbc.sql("update id_tag set status = 'BLOCKED' where id_tag = 'DEMO-0042'").update();

    flyway.migrate();

    assertThat(jdbc.sql("select count(*) from id_tag").query(Long.class).single()).isEqualTo(100);
    assertThat(
            jdbc.sql("select status from id_tag where id_tag = 'DEMO-0042'")
                .query(String.class)
                .single())
        .isEqualTo("BLOCKED");
    assertThat(
            jdbc.sql(
                    """
                    select (select count(*) from tariff) || '/'
                        || (select count(*) from tariff_element) || '/'
                        || (select count(*) from price_component)
                    """)
                .query(String.class)
                .single())
        .isEqualTo("1/2/3");
    assertThat(jdbc.sql("select count(*) from payment_method").query(Long.class).single())
        .isEqualTo(100);
    assertThat(
            jdbc.sql("select count(*) from flyway_schema_history where version is null")
                .query(Long.class)
                .single())
        .isZero();
  }

  private long centsForTenKilowattHours(String stationId, Instant startedAt) {
    Instant stoppedAt = startedAt.plusSeconds(3600);
    Tariff tariff = tariffs.findInForce(stationId, startedAt).orElseThrow();
    return tariff
        .price(startedAt, stoppedAt, EnergyCurve.of(startedAt, 0, List.of(), stoppedAt, 10_000))
        .total()
        .cents();
  }

  /**
   * A database of its own: the demo data must not reach the container the other tests share, where
   * a test checks that there is none without the demo profile.
   */
  @TestConfiguration(proxyBeanMethods = false)
  static class DemoDatabase {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
      return new PostgreSQLContainer(
          TestcontainersConfiguration.byDigest(DockerCompose.image("postgres")));
    }
  }
}
