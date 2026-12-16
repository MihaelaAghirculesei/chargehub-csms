package io.github.mihaelaaghirculesei.csms.station;

/** What other modules may ask about the charging stations. */
public interface Stations {

  /** Whether a charging station with this id has ever booted. */
  boolean exists(String stationId);
}
