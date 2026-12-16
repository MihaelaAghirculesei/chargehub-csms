package io.github.mihaelaaghirculesei.csms.command.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RemoteCommandTest {

  private static final Instant SENT = Instant.parse("2026-12-15T10:00:00Z");
  private static final Duration STALE_AFTER = Duration.ofMinutes(2);

  private final RemoteCommand pending =
      RemoteCommand.remoteStart(UUID.randomUUID(), "CP-1", null, "TAG-1", "operator-ui", SENT);

  @Test
  void startsPendingWithWhoSentItAndWhen() {
    assertThat(pending.type()).isEqualTo(CommandType.REMOTE_START);
    assertThat(pending.status()).isEqualTo(CommandStatus.PENDING);
    assertThat(pending.requestedBy()).isEqualTo("operator-ui");
    assertThat(pending.requestedAt()).isEqualTo(SENT);
    assertThat(pending.answeredAt()).isNull();
  }

  @Test
  void stopsTheTransactionItNamesOnTheConnectorOfTheSession() {
    RemoteCommand stop =
        RemoteCommand.remoteStop(UUID.randomUUID(), "CP-1", 2, 42, "operator-ui", SENT);

    assertThat(stop.type()).isEqualTo(CommandType.REMOTE_STOP);
    assertThat(stop.transactionId()).isEqualTo(42);
    assertThat(stop.connectorId()).isEqualTo(2);
    assertThat(stop.idTag()).isNull();
    assertThat(stop.status()).isEqualTo(CommandStatus.PENDING);
  }

  @Test
  void staysPendingWhileAnAnswerCanStillCome() {
    assertThat(pending.statusAt(SENT.plus(STALE_AFTER).minusMillis(1), STALE_AFTER))
        .isEqualTo(CommandStatus.PENDING);
  }

  /** Only a restart leaves a command pending this long: nothing will record its answer. */
  @Test
  void showsACommandPendingForTooLongAsTimedOut() {
    assertThat(pending.statusAt(SENT.plus(STALE_AFTER), STALE_AFTER))
        .isEqualTo(CommandStatus.TIMED_OUT);
  }

  @Test
  void keepsAFinalStatusHoweverOld() {
    RemoteCommand accepted =
        new RemoteCommand(
            pending.id(),
            pending.type(),
            pending.stationId(),
            pending.connectorId(),
            pending.idTag(),
            pending.transactionId(),
            CommandStatus.ACCEPTED,
            pending.requestedBy(),
            SENT,
            SENT.plusSeconds(1));

    assertThat(accepted.statusAt(SENT.plus(Duration.ofDays(1)), STALE_AFTER))
        .isEqualTo(CommandStatus.ACCEPTED);
  }
}
