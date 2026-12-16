package io.github.mihaelaaghirculesei.csms.command.infrastructure;

import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommand;
import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommandRepository;
import io.github.mihaelaaghirculesei.csms.ocpp.ChargePointNotConnectedException;
import io.github.mihaelaaghirculesei.csms.session.SessionSnapshot;
import io.github.mihaelaaghirculesei.csms.session.Sessions;
import io.github.mihaelaaghirculesei.csms.station.Stations;
import io.github.mihaelaaghirculesei.ocpp.call.CallInProgressException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@Tag(name = "Commands", description = "Commands sent to charge points, and how they ended")
class CommandController {

  // CiString20Type in OCPP 1.6.
  private static final int ID_TAG_MAX_LENGTH = 20;

  private final RemoteCommands remoteCommands;
  private final RemoteCommandRepository commands;
  private final Stations stations;
  private final Sessions sessions;
  private final CommandProperties properties;
  private final Clock clock;

  CommandController(
      RemoteCommands remoteCommands,
      RemoteCommandRepository commands,
      Stations stations,
      Sessions sessions,
      CommandProperties properties,
      Clock clock) {
    this.remoteCommands = remoteCommands;
    this.commands = commands;
    this.stations = stations;
    this.sessions = sessions;
    this.properties = properties;
    this.clock = clock;
  }

  @PostMapping("/api/v1/stations/{id}/remote-start")
  // Acting on a charge point needs the operator role (docs/adr/0029).
  @PreAuthorize("hasRole('operator')")
  @Operation(
      operationId = "remoteStart",
      summary = "Ask a charging station to start charging for a tag",
      description =
          "Answers at once. The command is pending until the station answers: read it at the"
              + " address in Location.")
  @ApiResponse(responseCode = "202")
  @ApiResponse(
      responseCode = "400",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  @ApiResponse(
      responseCode = "404",
      description = "No such station",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  @ApiResponse(
      responseCode = "409",
      description = "The station is not connected, or is answering another command",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  ResponseEntity<CommandResponse> remoteStart(
      @PathVariable String id,
      @RequestBody RemoteStartRequest request,
      @AuthenticationPrincipal Jwt caller) {
    String idTag = request.idTag();
    if (idTag == null || idTag.isBlank() || idTag.length() > ID_TAG_MAX_LENGTH) {
      throw badRequest("idTag must have 1 to " + ID_TAG_MAX_LENGTH + " characters");
    }
    Integer connectorId = request.connectorId();
    if (connectorId != null && connectorId < 1) {
      throw badRequest("connectorId must be 1 or more");
    }
    if (!stations.exists(id)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No charging station " + id);
    }
    String requester = requester(caller);
    return accepted(id, () -> remoteCommands.remoteStart(id, connectorId, idTag, requester));
  }

  @PostMapping("/api/v1/sessions/{id}/remote-stop")
  @PreAuthorize("hasRole('operator')")
  @Operation(
      operationId = "remoteStop",
      summary = "Ask the charging station of a session to stop charging",
      description =
          "Answers at once. The command is pending until the station answers: read it at the"
              + " address in Location. The session completes when the station reports the stop.")
  @ApiResponse(responseCode = "202")
  @ApiResponse(
      responseCode = "400",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  @ApiResponse(
      responseCode = "404",
      description = "No such session",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  @ApiResponse(
      responseCode = "409",
      description =
          "The session is already completed, or its station is not connected or is answering"
              + " another command",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  ResponseEntity<CommandResponse> remoteStop(
      @PathVariable int id, @AuthenticationPrincipal Jwt caller) {
    SessionSnapshot session =
        sessions
            .find(id)
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No session " + id));
    if (!session.open()) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Session " + id + " is already completed");
    }
    String requester = requester(caller);
    return accepted(session.stationId(), () -> remoteCommands.remoteStop(session, requester));
  }

  // Both refusals of the station mean the command did not leave: the client may try again.
  private ResponseEntity<CommandResponse> accepted(String stationId, Supplier<RemoteCommand> send) {
    RemoteCommand command;
    try {
      command = send.get();
    } catch (ChargePointNotConnectedException e) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Charging station " + stationId + " is not connected");
    } catch (CallInProgressException e) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT,
          "Charging station " + stationId + " is answering another command; try again shortly");
    }
    return ResponseEntity.accepted()
        .location(
            ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/v1/commands/{id}")
                .buildAndExpand(command.id())
                .toUri())
        .body(CommandResponse.of(command, clock.instant(), properties.staleAfter()));
  }

  @GetMapping("/api/v1/commands/{id}")
  @PreAuthorize("hasRole('viewer')")
  @Operation(operationId = "getCommand", summary = "Get a command and how it ended")
  @ApiResponse(responseCode = "200")
  @ApiResponse(
      responseCode = "400",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  @ApiResponse(
      responseCode = "404",
      description = "No such command",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  CommandResponse getCommand(@PathVariable UUID id) {
    return commands
        .find(id)
        .map(command -> CommandResponse.of(command, clock.instant(), properties.staleAfter()))
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No command " + id));
  }

  // The client id for a client credentials token of Keycloak; the subject for any other token.
  private static String requester(Jwt caller) {
    @Nullable String client = caller.getClaimAsString("azp");
    if (client != null) {
      return client;
    }
    @Nullable String subject = caller.getSubject();
    return subject == null ? "unknown" : subject;
  }

  private static ResponseStatusException badRequest(String detail) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
  }
}
