package io.github.mihaelaaghirculesei.csms.station.infrastructure;

import io.github.mihaelaaghirculesei.csms.station.Stations;
import org.springframework.stereotype.Component;

@Component
class JpaStations implements Stations {

  private final ChargingStationEntities entities;

  JpaStations(ChargingStationEntities entities) {
    this.entities = entities;
  }

  @Override
  public boolean exists(String stationId) {
    return entities.existsById(stationId);
  }
}
