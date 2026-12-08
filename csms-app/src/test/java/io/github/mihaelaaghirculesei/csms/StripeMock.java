package io.github.mihaelaaghirculesei.csms;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/**
 * One stripe-mock container for the whole test run, as for the database: every application context
 * needs a Stripe to talk to, and stripe-mock needs no account (docs/adr/0025).
 */
@TestConfiguration(proxyBeanMethods = false)
public class StripeMock {

  private static final int PORT = 12111;
  private static final String API_KEY = "sk_test_stripemock";

  // Not a bean, for the same reason as the database in TestcontainersConfiguration.
  private static final GenericContainer<?> CONTAINER =
      new GenericContainer<>(
              TestcontainersConfiguration.byDigest(DockerCompose.image("stripe-mock")))
          .withExposedPorts(PORT)
          .waitingFor(Wait.forListeningPort());

  static {
    CONTAINER.start();
  }

  @Bean
  DynamicPropertyRegistrar stripeMockProperties() {
    return registry -> {
      registry.add("chargehub.payment.stripe.api-base", StripeMock::baseUrl);
      registry.add("chargehub.payment.stripe.api-key", () -> API_KEY);
    };
  }

  public static String baseUrl() {
    return "http://" + CONTAINER.getHost() + ":" + CONTAINER.getMappedPort(PORT);
  }

  public static String apiKey() {
    return API_KEY;
  }

  /** The same settings, for a test that starts an application of its own. */
  public static String[] properties() {
    return new String[] {
      "chargehub.payment.stripe.api-base=" + baseUrl(),
      "chargehub.payment.stripe.api-key=" + API_KEY
    };
  }
}
