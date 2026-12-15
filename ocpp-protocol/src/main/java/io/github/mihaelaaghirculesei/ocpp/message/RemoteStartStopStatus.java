package io.github.mihaelaaghirculesei.ocpp.message;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Whether a charge point takes a remote start or stop: it says so before acting on it. */
public enum RemoteStartStopStatus {
  @JsonProperty("Accepted")
  ACCEPTED,
  @JsonProperty("Rejected")
  REJECTED
}
