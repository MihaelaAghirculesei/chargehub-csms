package io.github.mihaelaaghirculesei.csms.session.domain;

import io.github.mihaelaaghirculesei.csms.session.RegisterReading;
import java.util.List;
import java.util.Optional;

/** Where the readings of sessions are kept. Readings are only ever added. */
public interface MeterReadingRepository {

  /**
   * Stores all readings of one message together: either all of them are kept or none. A reading
   * with the same time, measurand, phase, location and context as a stored one is skipped.
   *
   * @return the energy register readings that go backwards because of the stored ones: a stored
   *     reading can go back itself, or make the reading after it by station time go back
   */
  List<RegisterDrop> addAll(int transactionId, List<MeterReading> readings);

  /**
   * The readings of the energy register of the whole connector in a session, by station time. A
   * reading for one phase, for another location or in signed format is left out, and so is a second
   * reading at the same time.
   */
  List<RegisterReading> registerReadings(int transactionId);

  /** The last of {@link #registerReadings}, read on its own. */
  Optional<RegisterReading> latestRegisterReading(int transactionId);
}
