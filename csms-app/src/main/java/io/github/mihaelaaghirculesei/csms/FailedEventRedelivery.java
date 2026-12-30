package io.github.mihaelaaghirculesei.csms;

import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.stereotype.Component;

/**
 * Delivers again, while the application runs, an event whose listener failed, such as a capture
 * that failed while the database was away (docs/adr/0034).
 *
 * <p>Safe on several instances at once: the registry claims a publication with a conditional update
 * before it delivers it, so only one instance delivers each attempt.
 */
@Component
class FailedEventRedelivery {

  private static final String PUBLICATION_ID = "publicationId";

  private static final Logger log = LoggerFactory.getLogger(FailedEventRedelivery.class);

  private final Clock clock;
  private final IncompleteEventPublications publications;
  private final EventRedeliveryProperties properties;

  FailedEventRedelivery(
      Clock clock, IncompleteEventPublications publications, EventRedeliveryProperties properties) {
    this.clock = clock;
    this.publications = publications;
    this.properties = properties;
  }

  // Reads every outstanding publication, not a batch of failed ones: a batch filled with events
  // that used up their attempts would hide the ones still due. The table holds only outstanding
  // work, so it is small.
  void run() {
    Instant now = clock.instant();
    publications.resubmitIncompletePublications(publication -> due(publication, now));
  }

  // Only a failed one: a publication still being delivered, or already claimed, is left alone.
  private boolean due(EventPublication publication, Instant now) {
    if (publication.getStatus() != EventPublication.Status.FAILED) {
      return false;
    }
    int attempts = publication.getCompletionAttempts();
    if (!properties.due(attempts, publication.getLastPublicationDate(), now)) {
      return false;
    }
    int attempt = attempts + 1;
    // The last attempt is an error: if it fails, the event waits for a restart, which needs a
    // person.
    (attempt == properties.maxAttempts() ? log.atError() : log.atWarn())
        .addKeyValue(PUBLICATION_ID, publication.getIdentifier())
        .log(
            "Delivering event publication {} again, attempt {} of {}",
            publication.getIdentifier(),
            attempt,
            properties.maxAttempts());
    return true;
  }
}
