package io.github.mihaelaaghirculesei.csms.billing.infrastructure;

import io.github.mihaelaaghirculesei.csms.billing.domain.ChargeDetailRecordRepository;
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

/** The charge detail records as the API shows them, see docs/adr/0028. */
@RestController
@RequestMapping("/api/v1/charge-detail-records")
@Tag(name = "Charge detail records", description = "The bill of each completed session")
// Reading needs the viewer role, which an operator has too (docs/adr/0029).
@PreAuthorize("hasRole('viewer')")
class ChargeDetailRecordController {

  private final ChargeDetailRecordPages pages;
  private final ChargeDetailRecordRepository records;

  ChargeDetailRecordController(
      ChargeDetailRecordPages pages, ChargeDetailRecordRepository records) {
    this.pages = pages;
    this.records = records;
  }

  @GetMapping
  @Operation(
      operationId = "listChargeDetailRecords",
      summary = "List the charge detail records, newest first")
  @ApiResponse(responseCode = "200")
  @ApiResponse(
      responseCode = "400",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  CursorPage<ChargeDetailRecordSummaryResponse> list(
      @Parameter(description = "The nextCursor of the previous page; left out for the first page")
          @RequestParam(required = false)
          @Nullable String cursor,
      @Parameter(
              description = "How many records the page holds at most",
              schema =
                  @Schema(
                      type = "integer",
                      minimum = "1",
                      maximum = "" + PageQuery.MAX_LIMIT,
                      defaultValue = "" + PageQuery.DEFAULT_LIMIT))
          @RequestParam(defaultValue = "" + PageQuery.DEFAULT_LIMIT)
          int limit) {
    PageQuery query = PageQuery.of(cursor, limit);
    return CursorPage.of(pages.find(query), query, record -> String.valueOf(record.id()));
  }

  @GetMapping("/{id}")
  @Operation(
      operationId = "getChargeDetailRecord",
      summary = "Get a charge detail record with its cost lines")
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
  ChargeDetailRecordResponse get(@PathVariable int id) {
    return records
        .find(id)
        .map(ChargeDetailRecordResponse::of)
        .orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "No charge detail record " + id));
  }
}
