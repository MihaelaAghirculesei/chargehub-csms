package io.github.mihaelaaghirculesei.csms;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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

@SpringBootTest
@Import({TestcontainersConfiguration.class, EventPublicationRegistryTest.Listener.class})
class EventPublicationRegistryTest {

  @Autowired private ApplicationEventPublisher events;
  @Autowired private TransactionTemplate transactions;
  @Autowired private JdbcClient jdbc;
  @Autowired private Listener listener;

  @Test
  void storesNothingWhenTheTransactionThatRaisesTheEventRollsBack() {
    String id = UUID.randomUUID().toString();

    transactions.executeWithoutResult(status -> {
      events.publishEvent(new Happened(id));
      status.setRollbackOnly();
    });

    assertThat(listener.handled()).doesNotContain(id);
    assertThat(outstanding(id)).isZero();
  }

  @Test
  void forgetsAnEventOnceItsListenerCompletes() {
    String id = UUID.randomUUID().toString();

    transactions.executeWithoutResult(status -> events.publishEvent(new Happened(id)));

    assertThat(listener.handled()).contains(id);
    assertThat(outstanding(id)).isZero();
  }

  @Test
  void deliversAFailedEventAgainAfterARestart() {
    String id = UUID.randomUUID().toString();
    listener.failOnce(id);

    transactions.executeWithoutResult(status -> events.publishEvent(new Happened(id)));
    assertThat(outstanding(id)).isOne();

    try (ConfigurableApplicationContext restarted = restart()) {
      assertThat(restarted.getBean(Listener.class).handled()).contains(id);
    }
    assertThat(outstanding(id)).isZero();
  }

  private long outstanding(String id) {
    return jdbc.sql(
            "select count(*) from event_publication where serialized_event like ? "
                + "and completion_date is null")
        .param("%" + id + "%")
        .query(Long.class)
        .single();
  }

  /** A second instance of the application on the same database, as after a crash. */
  private ConfigurableApplicationContext restart() {
    PostgreSQLContainer postgres = TestcontainersConfiguration.postgres();
    return new SpringApplicationBuilder(CsmsApplication.class, Listener.class)
        .properties(
            "spring.datasource.url=" + postgres.getJdbcUrl(),
            "spring.datasource.username=" + postgres.getUsername(),
            "spring.datasource.password=" + postgres.getPassword(),
            "server.port=0")
        .properties(StripeMock.properties())
        .run();
  }

  record Happened(String id) {}

  /** Read through methods: the registry puts the listener behind a proxy, which has no state. */
  static class Listener {

    private final Set<String> handled = ConcurrentHashMap.newKeySet();
    private final Set<String> failOnce = ConcurrentHashMap.newKeySet();

    Set<String> handled() {
      return handled;
    }

    void failOnce(String id) {
      failOnce.add(id);
    }

    @TransactionalEventListener
    void on(Happened event) {
      if (failOnce.remove(event.id())) {
        throw new IllegalStateException("Fails the first time");
      }
      handled.add(event.id());
    }
  }
}
