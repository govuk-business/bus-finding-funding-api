package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jspecify.annotations.Nullable;

@Schema(description = "What happened to one scheme in a set of changes, or for a check what would happen.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChangeSetOutcome(
        @Schema(description = "The scheme's identifier.", requiredMode = REQUIRED)
        String id,

        @Schema(
                allowableValues = {"added", "changed", "closed", "unchanged"},
                requiredMode = REQUIRED)
        String outcome,

        @Schema(
                description = "The version the scheme was checked against. Send it back when saving. Left out for a "
                        + "new scheme.",
                minimum = "0")
        @Nullable Integer version,

        @Schema(
                description = "The version after saving. Given when the set was saved and the scheme was added, "
                        + "changed or closed.",
                minimum = "1")
        @Nullable Integer newVersion,

        @Schema(
                description = "The properties that differ from the version held, by name, for a scheme that is changed "
                        + "or closed. A change to the lowest amount is given as `amount`. `sourceType` and `checkedBy` "
                        + "are included.",
                example = "[\"amount\", \"closesOn\"]")
        @Nullable List<String> changedProperties) {}
