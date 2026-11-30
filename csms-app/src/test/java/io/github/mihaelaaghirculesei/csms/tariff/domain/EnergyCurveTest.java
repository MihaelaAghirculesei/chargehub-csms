package io.github.mihaelaaghirculesei.csms.tariff.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mihaelaaghirculesei.csms.shared.Energy;
import io.github.mihaelaaghirculesei.csms.tariff.domain.EnergyCurve.Reading;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class EnergyCurveTest {

  private static final Instant START = Instant.parse("2026-11-30T10:00:00Z");
  private static final Instant STOP = START.plus(Duration.ofHours(1));

  @Test
  void spreadsTheEnergyEvenlyWithoutReadings() {
    EnergyCurve curve = EnergyCurve.of(START, 0, List.of(), STOP, 1000);

    assertThat(curve.between(START, minutes(30))).isEqualTo(new Energy(500));
    assertThat(curve.total()).isEqualTo(new Energy(1000));
  }

  @Test
  void putsTheEnergyWhereTheReadingsSayItWent() {
    // Fast first, slow at the end: splitting by time would give 500 Wh to each half.
    EnergyCurve curve = EnergyCurve.of(START, 0, List.of(reading(30, 900)), STOP, 1000);

    assertThat(curve.between(START, minutes(30))).isEqualTo(new Energy(900));
    assertThat(curve.between(minutes(30), STOP)).isEqualTo(new Energy(100));
  }

  @Test
  void interpolatesOnlyBetweenTheTwoPointsAroundAMoment() {
    EnergyCurve curve = EnergyCurve.of(START, 0, List.of(reading(30, 900)), STOP, 1000);

    // 450 Wh at 10:15, halfway to 900; 950 Wh at 10:45, halfway from 900 to 1000.
    assertThat(curve.between(minutes(15), minutes(45))).isEqualTo(new Energy(500));
  }

  @Test
  void countsNothingOutsideTheSession() {
    EnergyCurve curve = EnergyCurve.of(START, 200, List.of(), STOP, 1200);

    assertThat(curve.between(START.minus(Duration.ofHours(1)), START)).isEqualTo(Energy.ZERO);
    assertThat(curve.between(STOP, STOP.plus(Duration.ofHours(1)))).isEqualTo(Energy.ZERO);
    assertThat(curve.between(Instant.EPOCH, Instant.MAX)).isEqualTo(new Energy(1000));
  }

  @Test
  void holdsAReadingThatGoesBack() {
    EnergyCurve curve =
        EnergyCurve.of(START, 0, List.of(reading(20, 600), reading(40, 400)), STOP, 1000);

    assertThat(curve.between(minutes(20), minutes(40))).isEqualTo(Energy.ZERO);
    assertThat(curve.between(minutes(40), STOP)).isEqualTo(new Energy(400));
  }

  @Test
  void holdsAReadingAboveMeterStop() {
    EnergyCurve curve = EnergyCurve.of(START, 0, List.of(reading(30, 1200)), STOP, 1000);

    assertThat(curve.between(START, minutes(30))).isEqualTo(new Energy(1000));
    assertThat(curve.between(minutes(30), STOP)).isEqualTo(Energy.ZERO);
  }

  @Test
  void givesNoEnergyWhenMeterStopIsBelowMeterStart() {
    EnergyCurve curve = EnergyCurve.of(START, 1000, List.of(reading(30, 1100)), STOP, 900);

    assertThat(curve.total()).isEqualTo(Energy.ZERO);
    assertThat(curve.between(START, STOP)).isEqualTo(Energy.ZERO);
  }

  @Test
  void addsUpToTheTotalHoweverTheSessionIsCut() {
    EnergyCurve curve =
        EnergyCurve.of(START, 7, List.of(reading(13, 337), reading(41, 1999)), STOP, 2503);
    long[] cuts = {0, 7, 11, 19, 23, 29, 31, 37, 43, 47, 53, 59, 60};

    long sum = 0;
    for (int i = 1; i < cuts.length; i++) {
      sum += curve.between(minutes(cuts[i - 1]), minutes(cuts[i])).wattHours();
    }

    assertThat(sum).isEqualTo(curve.total().wattHours()).isEqualTo(2496);
  }

  @Test
  void ignoresReadingsOutsideTheSessionAndTakesTheOthersInTimeOrder() {
    List<Reading> readings =
        List.of(reading(45, 950), reading(-5, 9999), reading(15, 600), reading(75, 1));
    EnergyCurve curve = EnergyCurve.of(START, 0, readings, STOP, 1000);

    assertThat(curve.between(START, minutes(15))).isEqualTo(new Energy(600));
    assertThat(curve.between(minutes(15), minutes(45))).isEqualTo(new Energy(350));
  }

  @Test
  void keepsTheHigherOfTwoReadingsTakenAtTheSameMoment() {
    EnergyCurve curve =
        EnergyCurve.of(START, 0, List.of(reading(30, 400), reading(30, 700)), STOP, 1000);

    assertThat(curve.between(START, minutes(30))).isEqualTo(new Energy(700));
  }

  @Test
  void deliversEverythingAtOnceInASessionThatStopsWhenItStarts() {
    EnergyCurve curve = EnergyCurve.of(START, 100, List.of(), START, 150);

    assertThat(curve.total()).isEqualTo(new Energy(50));
    assertThat(curve.between(START.minusSeconds(1), START)).isEqualTo(Energy.ZERO);
    assertThat(curve.between(START, START.plusSeconds(1))).isEqualTo(new Energy(50));
  }

  @Test
  void takesAStopBeforeTheStartAsAStopAtTheStart() {
    EnergyCurve curve = EnergyCurve.of(START, 100, List.of(), START.minusSeconds(60), 150);

    assertThat(curve.total()).isEqualTo(new Energy(50));
  }

  @Test
  void handlesSessionsOfMonthsWithoutOverflow() {
    Instant stop = START.plus(Duration.ofDays(90));
    EnergyCurve curve = EnergyCurve.of(START, 0, List.of(), stop, 9_000_000_000L);

    assertThat(curve.between(START, START.plus(Duration.ofDays(45))))
        .isEqualTo(new Energy(4_500_000_000L));
  }

  @Test
  void refusesAnIntervalThatEndsBeforeItStarts() {
    EnergyCurve curve = EnergyCurve.of(START, 0, List.of(), STOP, 1000);
    Instant later = minutes(30);

    assertThatThrownBy(() -> curve.between(later, START))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static Instant minutes(long minutes) {
    return START.plus(Duration.ofMinutes(minutes));
  }

  private static Reading reading(long minutes, long wattHours) {
    return new Reading(minutes(minutes), wattHours);
  }
}
