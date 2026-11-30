package io.github.mihaelaaghirculesei.csms.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class EnergyTest {

  @ParameterizedTest(name = "{0} Wh is {1} kWh")
  @CsvSource({"12345, 12.345", "1, 0.001", "0, 0.000", "11000, 11.000"})
  void givesTheExactAmountInKilowattHours(long wattHours, String kilowattHours) {
    assertThat(new Energy(wattHours).kilowattHours()).isEqualTo(kilowattHours);
  }

  @Test
  void addsAndSubtracts() {
    Energy register = new Energy(5500);

    assertThat(register.plus(new Energy(1833))).isEqualTo(new Energy(7333));
    assertThat(register.minus(new Energy(1833))).isEqualTo(new Energy(3667));
    assertThat(register.minus(register)).isEqualTo(Energy.ZERO);
  }

  @Test
  void isNeverNegative() {
    Energy little = new Energy(1);
    Energy more = new Energy(2);

    assertThatThrownBy(() -> new Energy(-1)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> little.minus(more)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void failsInsteadOfWrappingAround() {
    Energy most = new Energy(Long.MAX_VALUE);
    Energy one = new Energy(1);

    assertThatThrownBy(() -> most.plus(one)).isInstanceOf(ArithmeticException.class);
  }

  @Test
  void showsItsUnit() {
    assertThat(new Energy(5500)).hasToString("5500 Wh");
  }
}
