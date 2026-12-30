package io.github.mihaelaaghirculesei.csms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** A failed event is delivered again while the application runs, by one instance only. */
// Waits far below the defaults, so the attempts of a test happen within a second. One line per
// property: the test reads them as a properties file.
@SpringBootTest(properties = FailedEventRedeliveryTest.FAST)
@Import({TestcontainersConfiguration.class, FailedEventRedeliveryTest.Listener.class})
class FailedEventRedeliveryTest {

  static final String FAST =
      """
      chargehub.events.redelivery.first-delay=200ms
      chargehub.events.redelivery.max-delay=200ms
      chargehub.events.redelivery.max-attempts=3
      chargehub.events.redelivery.check-interval=100ms
      """;

  private static final Duration WAIT = Duration.ofSeconds(10);

  @Autowired private ApplicationEventPublisher events;
  @Autowired private TransactionTemplate transactions;
  @Autowired private JdbcClient jdbc;

  @Test
  void deliversAFailedEventAgainWithoutARestart() {
    String id = Listener.failing(1);

    publish(id);

    await().atMost(WAIT).until(() -> Listener.handled(id) == 1);
    assertThat(outstanding(id)).isZero();
  }

  @Test
  void stopsAfterTheLastAttempt() {
    String id = Listener.failing(Integer.MAX_VALUE);

    publish(id);

    await().atMost(WAIT).until(() -> attempts(id) == 3 && "FAILED".equals(status(id)));
    await().during(Duration.ofSeconds(1)).atMost(WAIT).until(() -> attempts(id) == 3);
    assertThat(Listener.handled(id)).isZero();
    // Other test classes share the database: none of them should find it at its next start.
    jdbc.sql("delete from event_publication where serialized_event like ?")
        .param("%" + id + "%")
        .update();
  }

  @Test
  void deliversEachAttemptFromOneInstanceOnly() {
    try (ConfigurableApplicationContext _ = secondInstance()) {
      String id = Listener.failing(1);

      publish(id);

      await().atMost(WAIT).until(() -> Listener.handled(id) == 1);
      await().during(Duration.ofSeconds(1)).atMost(WAIT).until(() -> Listener.handled(id) == 1);
      assertThat(outstanding(id)).isZero();
    }
  }

  private void publish(String id) {
    transactions.executeWithoutResult(_ -> events.publishEvent(new Happened(id)));
  }

  private long outstanding(String id) {
    return jdbc.sql(
            "select count(*) from event_publication where serialized_event like ?"
                + " and completion_date is null")
        .param("%" + id + "%")
        .query(Long.class)
        .single();
  }

  private int attempts(String id) {
    return jdbc.sql(
            "select coalesce(completion_attempts, 0) from event_publication"
                + " where serialized_event like ?")
        .param("%" + id + "%")
        .query(Integer.class)
        .optional()
        .orElse(0);
  }

  private String status(String id) {
    return jdbc.sql("select status from event_publication where serialized_event like ?")
        .param("%" + id + "%")
        .query(String.class)
        .optional()
        .orElse("");
  }

  /** A second instance of the application on the same database, with the same waits. */
  private static ConfigurableApplicationContext secondInstance() {
    PostgreSQLContainer postgres = TestcontainersConfiguration.postgres();
    return new SpringApplicationBuilder(CsmsApplication.class, Listener.class)
        .properties(FAST.strip().split("\n"))
        .properties(
            "spring.datasource.url=" + postgres.getJdbcUrl(),
            "spring.datasource.username=" + postgres.getUsername(),
            "spring.datasource.password=" + postgres.getPassword(),
            "server.port=0")
        .properties(StripeMock.properties())
        .run();
  }

  record Happened(String id) {}

  /**
   * Its state is static: both instances count into it, so a second delivery shows up whichever
   * instance made it.
   */
  static class Listener {

    private static final Map<String, AtomicInteger> failuresLeft = new ConcurrentHashMap<>();
    private static final Map<String, AtomicInteger> handled = new ConcurrentHashMap<>();

    static String failing(int times) {
      String id = UUID.randomUUID().toString();
      failuresLeft.put(id, new AtomicInteger(times));
      return id;
    }

    static int handled(String id) {
      AtomicInteger count = handled.get(id);
      return count == null ? 0 : count.get();
    }

    @TransactionalEventListener
    void on(Happened event) {
      AtomicInteger left = failuresLeft.get(event.id());
      if (left != null && left.getAndDecrement() > 0) {
        throw new IllegalStateException("Fails on purpose");
      }
      handled.computeIfAbsent(event.id(), _ -> new AtomicInteger()).incrementAndGet();
    }
  }
}
