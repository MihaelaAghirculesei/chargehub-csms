package io.github.mihaelaaghirculesei.csms.station.infrastructure;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@Tag(name = "Stations", description = "Charging stations and the status of their connectors")
class ConnectorStatusStreamController {

  private final ConnectorStatusBroadcaster broadcaster;

  ConnectorStatusStreamController(ConnectorStatusBroadcaster broadcaster) {
    this.broadcaster = broadcaster;
  }

  @GetMapping(
      path = "/api/v1/connector-status/stream",
      produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  @PreAuthorize("hasRole('viewer')")
  @Operation(
      operationId = "streamConnectorStatus",
      summary = "Follow the status of every connector as it changes",
      description =
          "Server-sent events named connector-status: first the current status of every"
              + " connector, then each change. A comment line keeps an idle connection open. The"
              + " connection ends after a while; reconnect to go on.")
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(
              mediaType = MediaType.TEXT_EVENT_STREAM_VALUE,
              schema = @Schema(implementation = ConnectorStatusEvent.class)))
  @ApiResponse(
      responseCode = "503",
      description = "Too many subscribers",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  SseEmitter stream() {
    return broadcaster.subscribe();
  }
}
