package io.github.mihaelaaghirculesei.csms.command.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.command.domain.CommandStatus;
import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommand;
import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommandRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class JdbcRemoteCommandRepositoryTest {

  // Microseconds, the precision of timestamptz, so the round trip is exact.
  private static final Instant SENT = Instant.parse("2026-12-15T10:00:00.123456Z");

  @Autowired private RemoteCommandRepository commands;

  @Test
  void keepsEveryFieldOfACommand() {
    RemoteCommand command =
        RemoteCommand.remoteStart(UUID.randomUUID(), "CP-REPO-1", 2, "TAG-1", "demo", SENT);

    commands.add(command);

    assertThat(commands.find(command.id())).contains(command);
  }

  @Test
  void keepsEveryFieldOfARemoteStop() {
    RemoteCommand command =
        RemoteCommand.remoteStop(UUID.randomUUID(), "CP-REPO-4", 1, 42, "demo", SENT);

    commands.add(command);

    assertThat(commands.find(command.id())).contains(command);
  }

  @Test
  void keepsAMissingConnector() {
    RemoteCommand command =
        RemoteCommand.remoteStart(UUID.randomUUID(), "CP-REPO-2", null, "TAG-1", "demo", SENT);

    commands.add(command);

    assertThat(commands.find(command.id()).orElseThrow().connectorId()).isNull();
  }

  @Test
  void finishesAPendingCommandOnceAndKeepsTheFirstOutcome() {
    RemoteCommand command =
        RemoteCommand.remoteStart(UUID.randomUUID(), "CP-REPO-3", null, "TAG-1", "demo", SENT);
    commands.add(command);
    Instant answered = SENT.plusSeconds(2);

    assertThat(commands.finish(command.id(), CommandStatus.TIMED_OUT, answered)).isTrue();
    assertThat(commands.finish(command.id(), CommandStatus.ACCEPTED, answered.plusSeconds(1)))
        .isFalse();

    RemoteCommand finished = commands.find(command.id()).orElseThrow();
    assertThat(finished.status()).isEqualTo(CommandStatus.TIMED_OUT);
    assertThat(finished.answeredAt()).isEqualTo(answered);
  }

  @Test
  void findsNoCommandThatWasNeverAdded() {
    assertThat(commands.find(UUID.randomUUID())).isEmpty();
  }
}
