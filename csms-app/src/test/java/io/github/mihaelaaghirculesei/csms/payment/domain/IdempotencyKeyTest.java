package io.github.mihaelaaghirculesei.csms.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mihaelaaghirculesei.csms.payment.domain.IdempotencyKey.Step;
import org.junit.jupiter.api.Test;

class IdempotencyKeyTest {

  @Test
  void namesTheSessionAndTheStep() {
    assertThat(IdempotencyKey.of(42, Step.CAPTURE).value())
        .isEqualTo("charging-session-42-capture");
  }

  @Test
  void givesTheSameKeyForTheSameStepOfTheSameSession() {
    assertThat(IdempotencyKey.of(42, Step.AUTHORIZE))
        .isEqualTo(IdempotencyKey.of(42, Step.AUTHORIZE));
  }

  @Test
  void givesEachStepAndEachSessionAKeyOfItsOwn() {
    assertThat(IdempotencyKey.of(42, Step.AUTHORIZE))
        .isNotEqualTo(IdempotencyKey.of(42, Step.CANCEL))
        .isNotEqualTo(IdempotencyKey.of(43, Step.AUTHORIZE));
  }

  @Test
  void refusesABlankKey() {
    assertThatThrownBy(() -> new IdempotencyKey(" ")).isInstanceOf(IllegalArgumentException.class);
  }
}
