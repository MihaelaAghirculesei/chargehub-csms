package io.github.mihaelaaghirculesei.csms.station.infrastructure;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Limits of the stream of connector statuses, see docs/adr/0031.
 *
 * @param keepAlive how long a connection may stay silent before a comment is sent, shorter than the
 *     idle timeout of common proxies
 * @param maxDuration how long a connection lasts before the client has to reconnect
 * @param maxSubscribers how many connections are served at once
 * @param queueCapacity how many changes may wait for a slow client before it is disconnected
 */
@ConfigurationProperties("chargehub.station.status-stream")
record StatusStreamProperties(
    @DefaultValue("15s") Duration keepAlive,
    @DefaultValue("30m") Duration maxDuration,
    @DefaultValue("100") int maxSubscribers,
    @DefaultValue("256") int queueCapacity) {

  StatusStreamProperties {
    if (maxSubscribers < 1 || queueCapacity < 1) {
      throw new IllegalArgumentException("Subscribers and queue capacity must be at least 1");
    }
  }
}
