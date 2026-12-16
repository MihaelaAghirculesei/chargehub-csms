package io.github.mihaelaaghirculesei.csms.station.infrastructure;

import io.github.mihaelaaghirculesei.csms.station.domain.ConnectorStatusChanged;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Sends the current status of every connector to each subscriber, then each change, see
 * docs/adr/0031.
 */
@Component
@EnableConfigurationProperties(StatusStreamProperties.class)
class ConnectorStatusBroadcaster {

  private static final Logger log = LoggerFactory.getLogger(ConnectorStatusBroadcaster.class);

  private final ConnectorStatuses statuses;
  private final StatusStreamProperties properties;
  private final Set<Subscriber> subscribers = ConcurrentHashMap.newKeySet();

  ConnectorStatusBroadcaster(ConnectorStatuses statuses, StatusStreamProperties properties) {
    this.statuses = statuses;
    this.properties = properties;
  }

  /**
   * @throws ResponseStatusException with 503 when the limit of subscribers is reached
   */
  SseEmitter subscribe() {
    Subscriber subscriber = new Subscriber(new SseEmitter(properties.maxDuration().toMillis()));
    synchronized (subscribers) {
      if (subscribers.size() >= properties.maxSubscribers()) {
        throw new ResponseStatusException(
            HttpStatus.SERVICE_UNAVAILABLE, "Too many subscribers; try again later");
      }
      // Registered before the current statuses are read: a change in between waits in the queue.
      subscribers.add(subscriber);
    }
    subscriber.start();
    return subscriber.emitter;
  }

  // Not a transactional listener: Spring Modulith would store a publication of every change for
  // it, and a stream has nothing to deliver again after a restart. A change is still sent only
  // once its transaction has committed.
  @EventListener
  void on(ConnectorStatusChanged change) {
    ConnectorStatusEvent event = ConnectorStatusEvent.of(change);
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              broadcast(event);
            }
          });
    } else {
      broadcast(event);
    }
  }

  int subscriberCount() {
    return subscribers.size();
  }

  private void broadcast(ConnectorStatusEvent event) {
    subscribers.forEach(subscriber -> subscriber.offer(event));
  }

  private final class Subscriber {

    private final SseEmitter emitter;
    private final BlockingQueue<ConnectorStatusEvent> queue =
        new ArrayBlockingQueue<>(properties.queueCapacity());
    private final Thread writer =
        Thread.ofVirtual().name("connector-status-stream").unstarted(this::write);
    private volatile boolean closed;

    Subscriber(SseEmitter emitter) {
      this.emitter = emitter;
      emitter.onCompletion(this::close);
      emitter.onTimeout(emitter::complete);
      emitter.onError(_ -> close());
    }

    void start() {
      writer.start();
    }

    void offer(ConnectorStatusEvent event) {
      if (!queue.offer(event)) {
        log.warn("A subscriber of connector statuses fell behind and is disconnected");
        close();
        emitter.complete();
      }
    }

    private void write() {
      try {
        for (ConnectorStatusEvent event : statuses.all()) {
          send(event);
        }
        while (!closed) {
          ConnectorStatusEvent event =
              queue.poll(properties.keepAlive().toMillis(), TimeUnit.MILLISECONDS);
          if (event == null) {
            emitter.send(SseEmitter.event().comment("keep-alive"));
          } else {
            send(event);
          }
        }
      } catch (InterruptedException e) {
        // Closed while waiting for the next change.
      } catch (IOException | IllegalStateException e) {
        // The client went away, or the connection was completed meanwhile.
        close();
      } catch (RuntimeException e) {
        log.error("Streaming connector statuses failed", e);
        close();
        emitter.completeWithError(e);
      }
    }

    private void send(ConnectorStatusEvent event) throws IOException {
      emitter.send(SseEmitter.event().name(ConnectorStatusEvent.NAME).data(event));
    }

    private void close() {
      closed = true;
      subscribers.remove(this);
      if (Thread.currentThread() != writer) {
        writer.interrupt();
      }
    }
  }
}
