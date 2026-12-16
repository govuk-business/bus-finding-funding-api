package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/** Describes one scheme in a {@link ChangeSet}, for the specification. */
@Schema(description = "One scheme to add or change.", additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record ChangeSetItem(
        @Schema(requiredMode = REQUIRED) SchemeInSet scheme,

        @Schema(
                types = {"integer", "null"},
                minimum = "0",
                description =
                        "The version of the scheme that the check reported. When saving, leaving it out, or "
                                + "sending `null`, says that the scheme was new when the set was checked. Ignored when checking.")
        @Nullable Integer version) {}
