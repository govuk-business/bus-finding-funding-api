package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "How many schemes in a set had each outcome.")
public record ChangeSetCounts(
        @Schema(requiredMode = REQUIRED) int added,
        @Schema(requiredMode = REQUIRED) int changed,
        @Schema(requiredMode = REQUIRED) int closed,
        @Schema(requiredMode = REQUIRED) int unchanged) {

    public static ChangeSetCounts of(List<ChangeSetOutcome> outcomes) {
        return new ChangeSetCounts(
                count(outcomes, "added"),
                count(outcomes, "changed"),
                count(outcomes, "closed"),
                count(outcomes, "unchanged"));
    }

    private static int count(List<ChangeSetOutcome> outcomes, String outcome) {
        return (int)
                outcomes.stream().filter(one -> one.outcome().equals(outcome)).count();
    }
}
