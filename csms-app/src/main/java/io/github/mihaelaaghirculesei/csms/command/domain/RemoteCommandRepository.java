package io.github.mihaelaaghirculesei.csms.command.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RemoteCommandRepository {

  void add(RemoteCommand command);

  Optional<RemoteCommand> find(UUID id);

  /**
   * Gives a pending command its final status. A command already final keeps its own, so a late
   * answer never replaces a timeout.
   *
   * @return whether the command was pending
   */
  boolean finish(UUID id, CommandStatus status, Instant answeredAt);
}
