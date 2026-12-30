package io.github.mihaelaaghirculesei.csms;

import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A publication whose failure could not be recorded, because the database was away, is marked
 * failed once it is old enough, so it can be delivered again.
 */
// The redelivery waits an hour here: this test looks at the mark only.
@SpringBootTest(
    properties = {
      "spring.modulith.events.staleness.published=500ms",
      "spring.modulith.events.staleness.check-interval=200ms",
      "chargehub.events.redelivery.first-delay=1h",
      "chargehub.events.redelivery.max-delay=1h"
    })
@Import({TestcontainersConfiguration.class, StalePublicationTest.Listener.class})
class StalePublicationTest {

  private static final Duration WAIT = Duration.ofSeconds(10);

  @Autowired private ApplicationEventPublisher events;
  @Autowired private TransactionTemplate transactions;
  @Autowired private JdbcClient jdbc;

  @Test
  void marksAPublicationThatLooksInFlightForTooLongAsFailed() {
    String id = UUID.randomUUID().toString();
    Listener.failing.add(id);
    transactions.executeWithoutResult(_ -> events.publishEvent(new Happened(id)));
    await().atMost(WAIT).until(() -> "FAILED".equals(status(id)));

    // As if the database had been away when the listener failed: the failure was never written.
    jdbc.sql("update event_publication set status = 'PUBLISHED' where serialized_event like ?")
        .param("%" + id + "%")
        .update();

    await().atMost(WAIT).until(() -> "FAILED".equals(status(id)));
    // Other test classes share the database: none of them should find it at its next start.
    jdbc.sql("delete from event_publication where serialized_event like ?")
        .param("%" + id + "%")
        .update();
  }

  private String status(String id) {
    return jdbc.sql("select status from event_publication where serialized_event like ?")
        .param("%" + id + "%")
        .query(String.class)
        .optional()
        .orElse("");
  }

  record Happened(String id) {}

  static class Listener {

    static final Set<String> failing = ConcurrentHashMap.newKeySet();

    @TransactionalEventListener
    void on(Happened event) {
      if (failing.contains(event.id())) {
        throw new IllegalStateException("Fails on purpose");
      }
    }
  }
}
