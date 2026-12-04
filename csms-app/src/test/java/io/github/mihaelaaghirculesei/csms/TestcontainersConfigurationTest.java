package io.github.mihaelaaghirculesei.csms;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

class TestcontainersConfigurationTest {

  @Test
  void keepsTheSharedDatabaseRunningWhenAContextCloses() {
    ConfigurableApplicationContext context =
        new SpringApplicationBuilder(CsmsApplication.class, TestcontainersConfiguration.class)
            .properties("server.port=0")
            .run();

    context.close();

    assertThat(TestcontainersConfiguration.postgres().isRunning()).isTrue();
  }
}
