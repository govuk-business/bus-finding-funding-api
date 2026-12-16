package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@Schema(description = "What happened to each scheme in a set of changes, or for a check what would happen.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChangeSetResult(
        @Schema(
                allowableValues = {ChangeSet.CHECK_ONLY, ChangeSet.SAVE},
                requiredMode = REQUIRED)
        String mode,

        @Schema(
                description = "True for `save`, even if every scheme was already the same. Always false for "
                        + "`check-only`.",
                requiredMode = REQUIRED)
        boolean saved,

        @Schema(
                description = "Given when saving changed at least one scheme. The history of each scheme it changed "
                        + "has the same ID.")
        @Nullable UUID changeSetId,

        @Schema(requiredMode = REQUIRED) ChangeSetCounts counts,

        @Schema(description = "One for each scheme in the set, in the order sent.", requiredMode = REQUIRED)
        List<ChangeSetOutcome> results,

        @Schema(
                description = "The schemes of this origin that are not in the set. They are left alone. A person may "
                        + "want to close them.",
                requiredMode = REQUIRED)
        List<SchemeOrigin> notInSet) {}
