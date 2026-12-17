package io.github.mihaelaaghirculesei.csms.ocpp.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class JdbcChargePointCredentialsTest {

  @Autowired private JdbcChargePointCredentials credentials;
  @Autowired private JdbcClient jdbc;

  @Test
  void findsTheStoredHashOfAChargePoint() {
    jdbc.sql(
            """
            insert into charge_point_credential (charge_point_id, password_hash) values (?, ?)
            on conflict (charge_point_id) do nothing
            """)
        .params("CP-CREDENTIALS-1", "{bcrypt}$2a$04$stored")
        .update();

    assertThat(credentials.passwordHash("CP-CREDENTIALS-1")).contains("{bcrypt}$2a$04$stored");
  }

  @Test
  void findsNothingForAChargePointWithoutCredentials() {
    assertThat(credentials.passwordHash("CP-CREDENTIALS-NONE")).isEmpty();
  }
}
