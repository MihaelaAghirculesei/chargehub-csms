package io.github.mihaelaaghirculesei.csms.station.infrastructure;

import io.github.mihaelaaghirculesei.csms.station.domain.ChargingStationRepository;
import io.github.mihaelaaghirculesei.csms.web.CursorPage;
import io.github.mihaelaaghirculesei.csms.web.PageQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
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

/** The charging stations as the API shows them, see docs/adr/0028. */
@RestController
@RequestMapping("/api/v1/stations")
@Tag(name = "Stations", description = "Charging stations and the status of their connectors")
// Reading needs the viewer role, which an operator has too (docs/adr/0029).
@PreAuthorize("hasRole('viewer')")
class StationController {

  private final ChargingStationEntities entities;
  private final ChargingStationRepository stations;

  StationController(ChargingStationEntities entities, ChargingStationRepository stations) {
    this.entities = entities;
    this.stations = stations;
  }

  @GetMapping
  @Operation(operationId = "listStations", summary = "List the charging stations, ordered by id")
  @ApiResponse(responseCode = "200")
  @ApiResponse(
      responseCode = "400",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  CursorPage<StationSummaryResponse> list(
      @Parameter(description = "The nextCursor of the previous page; left out for the first page")
          @RequestParam(required = false)
          @Nullable String cursor,
      @Parameter(
              description = "How many stations the page holds at most",
              schema =
                  @Schema(
                      type = "integer",
                      minimum = "1",
                      maximum = "" + PageQuery.MAX_LIMIT,
                      defaultValue = "" + PageQuery.DEFAULT_LIMIT))
          @RequestParam(defaultValue = "" + PageQuery.DEFAULT_LIMIT)
          int limit) {
    PageQuery query = PageQuery.of(cursor, limit);
    // The empty string sorts before every id, so the first page needs no query of its own.
    String after = Objects.requireNonNullElse(query.after(), "");
    return CursorPage.of(
        entities.findByIdGreaterThanOrderById(after, query.fetchLimit()),
        query,
        StationSummaryResponse::id);
  }

  @GetMapping("/{id}")
  @Operation(operationId = "getStation", summary = "Get a charging station with its connectors")
  @ApiResponse(responseCode = "200")
  @ApiResponse(
      responseCode = "404",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  StationResponse get(@PathVariable String id) {
    return stations
        .findById(id)
        .map(StationResponse::of)
        .orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No charging station " + id));
  }
}
