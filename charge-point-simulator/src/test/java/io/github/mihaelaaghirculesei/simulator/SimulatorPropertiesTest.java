package io.github.mihaelaaghirculesei.simulator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mihaelaaghirculesei.simulator.SimulatorProperties.ChargePoints;
import io.github.mihaelaaghirculesei.simulator.SimulatorProperties.Faults;
import io.github.mihaelaaghirculesei.simulator.SimulatorProperties.Sessions;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

class SimulatorPropertiesTest {

  // Spring ignores a key it does not know, so a misspelt setting would turn the fault off quietly.
  @Test
  void queuesTransactionsOfflineInTheChaosProfile() throws IOException {
    Binder binder =
        new Binder(
            ConfigurationPropertySources.from(
                new YamlPropertySourceLoader()
                    .load("chaos", new ClassPathResource("application-chaos.yaml"))));

    SimulatorProperties properties =
        binder.bindOrCreate("chargehub.simulator", SimulatorProperties.class);

    assertThat(properties.sessions().offlineTransactions()).isTrue();
  }

  @Test
  void numbersTheChargePointsAfterThePrefix() {
    ChargePoints chargePoints = new ChargePoints(3, "SIM-", 2, Duration.ZERO, null);

    assertThat(chargePoints.ids()).containsExactly("SIM-0001", "SIM-0002", "SIM-0003");
  }

  @Test
  void givesTheIdTagsToTheChargePointsInTurn() {
    Sessions sessions =
        new Sessions(
            List.of("TAG-A", "TAG-B"),
            null,
            Duration.ofMinutes(5),
            Duration.ofMinutes(1),
            11_000,
            Duration.ofMinutes(1),
            false);

    assertThat(Stream.of(0, 1, 2).map(sessions::plan))
        .extracting(plan -> Objects.requireNonNull(plan).idTag())
        .containsExactly("TAG-A", "TAG-B", "TAG-A");
  }

  @Test
  void chargesNowhereWithoutIdTags() {
    Sessions sessions =
        new Sessions(
            List.of(),
            null,
            Duration.ofMinutes(5),
            Duration.ofMinutes(1),
            11_000,
            Duration.ofMinutes(1),
            false);

    assertThat(sessions.plan(0)).isNull();
  }

  @Test
  void givesEachChargePointATagNumberedLikeItself() {
    Sessions sessions =
        new Sessions(
            List.of(),
            "DEMO-",
            Duration.ofMinutes(5),
            Duration.ofMinutes(1),
            11_000,
            Duration.ofMinutes(1),
            false);

    assertThat(Stream.of(0, 1, 99).map(sessions::plan))
        .extracting(plan -> Objects.requireNonNull(plan).idTag())
        .containsExactly("DEMO-0001", "DEMO-0002", "DEMO-0100");
  }

  @Test
  void refusesIdTagsAndAPrefixTogether() {
    List<String> idTags = List.of("TAG-A");
    Duration minute = Duration.ofMinutes(1);

    assertThatThrownBy(() -> new Sessions(idTags, "DEMO-", minute, minute, 11_000, minute, false))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void refusesASimulatorWithoutChargePoints() {
    Duration none = Duration.ZERO;

    assertThatThrownBy(() -> new ChargePoints(0, "SIM-", 2, none, null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void refusesAChargePointWithoutConnectors() {
    Duration none = Duration.ZERO;

    assertThatThrownBy(() -> new ChargePoints(1, "SIM-", 0, none, null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void keepsEachClockSkewWithinTheConfiguredRange() {
    Duration minimum = Duration.ofMinutes(-5);
    Duration maximum = Duration.ofMinutes(5);
    Faults faults = new Faults(null, 0, 0, minimum, maximum);
    RandomGenerator random = RandomGenerator.of("L64X128MixRandom");

    List<Duration> skews = Stream.generate(() -> faults.clockSkew(random)).limit(1_000).toList();

    assertThat(skews)
        .allMatch(skew -> skew.compareTo(minimum) >= 0 && skew.compareTo(maximum) <= 0)
        .anyMatch(Duration::isNegative)
        .anyMatch(Duration::isPositive);
  }

  @Test
  void usesTheExactClockSkewWhenTheRangeIsOneValue() {
    Duration fixed = Duration.ofSeconds(90);
    Faults faults = new Faults(null, 0, 0, fixed, fixed);

    assertThat(faults.clockSkew(RandomGenerator.getDefault())).isEqualTo(fixed);
  }

  @Test
  void refusesAClockSkewRangeThatIsUpsideDown() {
    Duration minimum = Duration.ofMinutes(5);
    Duration maximum = Duration.ofMinutes(-5);

    assertThatThrownBy(() -> new Faults(null, 0, 0, minimum, maximum))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest
  @ValueSource(ints = {15, 41})
  void refusesAPasswordOfALengthOcppDoesNotAllow(int length) {
    Duration none = Duration.ZERO;
    String password = "p".repeat(length);

    assertThatThrownBy(() -> new ChargePoints(1, "SIM-", 2, none, password))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("16 to 40");
  }

  @Test
  void refusesANegativeStartSpread() {
    Duration negative = Duration.ofSeconds(-1);

    assertThatThrownBy(() -> new ChargePoints(1, "SIM-", 2, negative, null))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
