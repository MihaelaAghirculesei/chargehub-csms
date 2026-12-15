package io.github.mihaelaaghirculesei.csms.session.domain;

import io.github.mihaelaaghirculesei.csms.authorization.Authorization;
import io.github.mihaelaaghirculesei.csms.session.RegisterReading;
import io.github.mihaelaaghirculesei.csms.session.SessionCompleted;
import io.github.mihaelaaghirculesei.csms.session.SessionStarted;
import io.github.mihaelaaghirculesei.csms.shared.Energy;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A charging session.
 *
 * @param transactionId chosen by the central system before it answers the charge point
 * @param clockGapFlagged whether the start or the stop came with a station time far from the
 *     receive time, see {@link ClockGap}
 * @param stop null while the session is open
 */
public record Session(
    int transactionId,
    SessionStart start,
    TagStatus tagStatus,
    boolean clockGapFlagged,
    @Nullable SessionStop stop) {

  /**
   * Opens a session whatever the tag status. OCPP 1.6 asks the central system to store a refused
   * start too: the charge point decides whether to stop charging, and its later messages must match
   * a known transaction.
   *
   * @param tagAlreadyCharging whether the tag has another open session that was accepted
   * @param startGap how the station time of the start compares with its receive time
   */
  public static Session open(
      int transactionId,
      SessionStart start,
      Authorization.Status tagCheck,
      boolean tagAlreadyCharging,
      ClockGap startGap) {
    TagStatus tagStatus = TagStatus.of(tagCheck);
    if (tagStatus == TagStatus.ACCEPTED && tagAlreadyCharging) {
      tagStatus = TagStatus.CONCURRENT_TX;
    }
    return new Session(transactionId, start, tagStatus, startGap.flagged(), null);
  }

  public boolean authorized() {
    return tagStatus == TagStatus.ACCEPTED;
  }

  public boolean isOpen() {
    return stop == null;
  }

  /** Only the charge point that started a session may stop it. */
  public boolean startedBy(String stationId) {
    return start.stationId().equals(stationId);
  }

  /**
   * Closes the session.
   *
   * @param stopGap how the station time of the stop compares with its receive time
   * @throws IllegalStateException when it is already stopped: the first stop stays the true one
   */
  public Session close(SessionStop stop, ClockGap stopGap) {
    if (!isOpen()) {
      throw new IllegalStateException("Transaction " + transactionId + " is already stopped");
    }
    return new Session(transactionId, start, tagStatus, clockGapFlagged || stopGap.flagged(), stop);
  }

  /**
   * Whether the energy register was lower at the stop than at the start, which only a meter fault,
   * a replaced meter or a wrong unit explains. False while the session is open.
   */
  public boolean meterStopBelowStart() {
    SessionStop stopped = stop;
    return stopped != null && stopped.meterStop() < start.meterStart();
  }

  /**
   * The energy used so far: up to the stop of a stopped session, else up to the latest reading of
   * the energy register, else none at the start. None when the register went down, as in the charge
   * detail record.
   *
   * @param latest the latest register reading of the session, null when there is none
   */
  public EnergyUsed energyUsed(@Nullable RegisterReading latest) {
    SessionStop stopped = stop;
    if (stopped != null) {
      return used(stopped.meterStop(), stopped.stoppedAt());
    }
    if (latest != null) {
      return used(latest.wattHours(), latest.sampledAt());
    }
    return new EnergyUsed(Energy.ZERO, start.startedAt());
  }

  private EnergyUsed used(long register, Instant at) {
    return new EnergyUsed(new Energy(Math.max(0, register - start.meterStart())), at);
  }

  public SessionStarted started() {
    return new SessionStarted(
        transactionId,
        start.stationId(),
        start.connectorId(),
        start.idTag(),
        authorized(),
        start.startedAt());
  }

  /**
   * The event for a stopped session.
   *
   * @param readings the energy register readings stored for the session
   * @throws IllegalStateException while the session is open
   */
  public SessionCompleted completed(List<RegisterReading> readings) {
    SessionStop stopped = stop;
    if (stopped == null) {
      throw new IllegalStateException("Transaction " + transactionId + " is still open");
    }
    return new SessionCompleted(
        transactionId,
        start.stationId(),
        start.connectorId(),
        start.idTag(),
        authorized(),
        start.meterStart(),
        stopped.meterStop(),
        start.startedAt(),
        stopped.stoppedAt(),
        stopped.reason(),
        readings);
  }
}
