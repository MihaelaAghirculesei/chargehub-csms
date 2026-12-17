package io.github.mihaelaaghirculesei.csms;

import io.github.mihaelaaghirculesei.csms.ocpp.infrastructure.TestChargePointCredentials;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * One PostgreSQL container for the whole test run. Each distinct Spring test context connects to
 * this same container instead of starting one each.
 */
@TestConfiguration(proxyBeanMethods = false)
// Every application in a test checks access tokens and the passwords of charge points, so every
// one needs those of the tests.
@Import({StripeMock.class, TestAccessTokens.class, TestChargePointCredentials.class})
public class TestcontainersConfiguration {

  // Every cached context keeps its own connection pool open on this one server, so the default
  // limit of 100 connections runs out as test contexts are added.
  // Not a bean: Spring Boot closes a container bean with the context that holds it, so the first
  // context to close would stop the database of all the others. Testcontainers removes it when the
  // JVM exits.
  private static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(byDigest(DockerCompose.image("postgres")))
          .withCommand("postgres", "-c", "fsync=off", "-c", "max_connections=500");

  static {
    POSTGRES.start();
  }

  @Bean
  JdbcConnectionDetails sharedPostgres() {
    return new JdbcConnectionDetails() {
      @Override
      public String getUsername() {
        return POSTGRES.getUsername();
      }

      @Override
      public String getPassword() {
        return POSTGRES.getPassword();
      }

      @Override
      public String getJdbcUrl() {
        return POSTGRES.getJdbcUrl();
      }
    };
  }

  /** The shared container, for a test that starts an application of its own on it. */
  public static PostgreSQLContainer postgres() {
    return POSTGRES;
  }

  /**
   * Testcontainers cannot parse a reference with both tag and digest. Docker ignores the tag when a
   * digest is present, so pulling by digest alone fetches the same image.
   */
  static DockerImageName byDigest(String reference) {
    return DockerImageName.parse(reference.replaceFirst(":[^@/]+@", "@"));
  }
}
