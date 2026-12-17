package io.github.mihaelaaghirculesei.simulator;

import io.github.mihaelaaghirculesei.simulator.chargepoint.ChargePoint;
import java.net.http.HttpClient;
import java.time.Clock;
import java.util.List;
import java.util.random.RandomGenerator;
import java.util.stream.IntStream;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SimulatorProperties.class)
class SimulatorConfiguration {

  // One client for all charge points: each client owns a selector thread.
  @Bean
  HttpClient httpClient() {
    return HttpClient.newHttpClient();
  }

  @Bean
  ChargePointRunner chargePointRunner(HttpClient httpClient, SimulatorProperties properties) {
    RandomGenerator random = RandomGenerator.getDefault();
    List<String> ids = properties.chargePoints().ids();
    return new ChargePointRunner(
        IntStream.range(0, ids.size())
            .mapToObj(index ->
                new ChargePoint(
                    httpClient,
                    properties.centralSystem(),
                    ids.get(index),
                    properties.chargePoints().password(),
                    properties.callTimeout(),
                    properties.reconnect().policy(),
                    properties.faults().policy(),
                    properties.chargePoints().connectors(),
                    Clock.offset(Clock.systemUTC(), properties.faults().clockSkew(random)),
                    properties.sessions().plan(index)))
            .toList(),
        properties.chargePoints().startSpread());
  }
}
