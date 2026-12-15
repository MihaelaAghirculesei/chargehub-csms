package io.github.mihaelaaghirculesei.csms.session.infrastructure;

import io.github.mihaelaaghirculesei.csms.session.domain.MeterReadingRepository;
import io.github.mihaelaaghirculesei.csms.session.domain.Session;
import io.github.mihaelaaghirculesei.csms.session.domain.SessionRepository;
import io.github.mihaelaaghirculesei.csms.web.CursorPage;
import io.github.mihaelaaghirculesei.csms.web.PageQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** The charging sessions as the API shows them, see docs/adr/0028. */
@RestController
@RequestMapping("/api/v1/sessions")
@Tag(name = "Sessions", description = "Charging sessions and the energy they used")
// Reading needs the viewer role, which an operator has too (docs/adr/0029).
@PreAuthorize("hasRole('viewer')")
class SessionController {

  private final SessionPages pages;
  private final SessionRepository sessions;
  private final MeterReadingRepository readings;

  SessionController(
      SessionPages pages, SessionRepository sessions, MeterReadingRepository readings) {
    this.pages = pages;
    this.sessions = sessions;
    this.readings = readings;
  }

  @GetMapping
  @Operation(operationId = "listSessions", summary = "List the charging sessions, newest first")
  @ApiResponse(responseCode = "200")
  @ApiResponse(
      responseCode = "400",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  CursorPage<SessionSummaryResponse> list(
      @Parameter(description = "The nextCursor of the previous page; left out for the first page")
          @RequestParam(required = false)
          @Nullable String cursor,
      @Parameter(
              description = "How many sessions the page holds at most",
              schema =
                  @Schema(
                      type = "integer",
                      minimum = "1",
                      maximum = "" + PageQuery.MAX_LIMIT,
                      defaultValue = "" + PageQuery.DEFAULT_LIMIT))
          @RequestParam(defaultValue = "" + PageQuery.DEFAULT_LIMIT)
          int limit,
      @Parameter(description = "Only the sessions of this charging station")
          @RequestParam(required = false)
          @Nullable String stationId,
      @Parameter(description = "Only the sessions in this state") @RequestParam(required = false)
          @Nullable SessionState state) {
    PageQuery query = PageQuery.of(cursor, limit);
    return CursorPage.of(
        pages.find(query, stationId, state), query, session -> String.valueOf(session.id()));
  }

  @GetMapping("/{id}")
  @Operation(operationId = "getSession", summary = "Get a charging session")
  @ApiResponse(responseCode = "200")
  @ApiResponse(
      responseCode = "400",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  @ApiResponse(
      responseCode = "404",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  SessionResponse get(@PathVariable int id) {
    Session session =
        sessions
            .findById(id)
            .orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "No charging session " + id));
    // A stopped session needs no reading: its energy runs to the meter stop.
    return SessionResponse.of(
        session,
        session.energyUsed(
            session.isOpen() ? readings.latestRegisterReading(id).orElse(null) : null));
  }
}
