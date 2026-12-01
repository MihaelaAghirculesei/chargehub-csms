package io.github.mihaelaaghirculesei.csms;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class FlywayMigrationTest {

  @Autowired private JdbcClient jdbc;

  @Test
  void runsOnThePostgresVersionFromCompose() {
    String serverVersion = jdbc.sql("show server_version").query(String.class).single();
    String composeTag = DockerCompose.image("postgres").replaceAll("^postgres:([0-9.]+)-.*$", "$1");

    assertThat(serverVersion).startsWith(composeTag);
  }

  @Test
  void appliesEveryMigration() {
    List<Boolean> applied =
        jdbc.sql("select success from flyway_schema_history where version is not null")
            .query(Boolean.class)
            .list();

    assertThat(applied).hasSizeGreaterThanOrEqualTo(2).containsOnly(true);
  }

  @Test
  void addsNoDemoIdTagsWithoutTheDemoProfile() {
    long demoTags =
        jdbc.sql("select count(*) from id_tag where id_tag like 'DEMO-%'")
            .query(Long.class)
            .single();

    assertThat(demoTags).isZero();
  }

  @Test
  void addsNoDemoTariffWithoutTheDemoProfile() {
    long demoTariffs =
        jdbc.sql("select count(*) from tariff where id like 'DEMO-%'").query(Long.class).single();

    assertThat(demoTariffs).isZero();
  }
}
