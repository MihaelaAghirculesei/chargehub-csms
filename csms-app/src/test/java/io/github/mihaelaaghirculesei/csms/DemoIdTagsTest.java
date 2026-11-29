package io.github.mihaelaaghirculesei.csms;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@ActiveProfiles("demo")
class DemoIdTagsTest {

  @Autowired private JdbcClient jdbc;
  @Autowired private Flyway flyway;

  @Test
  void addsAnAcceptedTagForEachSimulatedChargePoint() {
    List<String> tags =
        jdbc.sql("select id_tag from id_tag where status = 'ACCEPTED' order by id_tag")
            .query(String.class)
            .list();

    assertThat(tags).hasSize(100).startsWith("DEMO-0001").endsWith("DEMO-0100");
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
            jdbc.sql("select count(*) from flyway_schema_history where version is null")
                .query(Long.class)
                .single())
        .isZero();
  }

  /**
   * A database of its own: the demo tags must not reach the container the other tests share, where
   * a test checks that there are none without the demo profile.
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
