package io.github.mihaelaaghirculesei.csms.ocpp.infrastructure;

import java.util.Optional;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * Gives every charge point of the tests the same password, so a test connects one with any id
 * without storing credentials first. Credentials a test does store take precedence, which lets a
 * test of authentication set a password of its own.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestChargePointCredentials {

  public static final String PASSWORD = "password-of-the-tests";

  // The lowest cost bcrypt allows: the tests hash and check passwords all the time.
  private static final String HASH = "{bcrypt}" + new BCryptPasswordEncoder(4).encode(PASSWORD);

  @Bean
  @Primary
  ChargePointCredentials anyChargePointOfTheTests(JdbcChargePointCredentials stored) {
    return id -> stored.passwordHash(id).or(() -> Optional.of(HASH));
  }
}
