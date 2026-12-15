package io.github.mihaelaaghirculesei.csms.command.infrastructure;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/**
 * @param connectorId the connector to charge on; left out, the charge point chooses a free one
 * @param idTag the tag the charge is for, as the driver's card would present it
 */
record RemoteStartRequest(
    @Schema(minimum = "1") @Nullable Integer connectorId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 1, maxLength = 20)
        @Nullable String idTag) {}
