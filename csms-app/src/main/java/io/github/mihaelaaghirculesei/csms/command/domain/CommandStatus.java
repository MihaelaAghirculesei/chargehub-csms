package io.github.mihaelaaghirculesei.csms.command.domain;

/** How far a command got. Every status but PENDING is final. */
public enum CommandStatus {
  /** Sent, and not answered yet. */
  PENDING,
  /** The charge point will act on it. */
  ACCEPTED,
  /** The charge point refused it, for example because it was already charging. */
  REJECTED,
  /** The charge point did not answer in time. */
  TIMED_OUT,
  /** The charge point answered with an error, or the connection was lost. */
  FAILED
}
