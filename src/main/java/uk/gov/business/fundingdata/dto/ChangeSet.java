package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Describes a set of changes, for the specification. As with {@link NewScheme}, a request is not read into this.
 * {@code OpenApiConfiguration} says that the origin must be a workbook.
 */
@Schema(
        description = "Several schemes from one workbook, to check or to save together.",
        additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record ChangeSet(
        @Schema(
                description = "check-only: run every check and report, but save nothing. save: save the whole set, or "
                        + "nothing.",
                allowableValues = {CHECK_ONLY, SAVE},
                requiredMode = REQUIRED)
        String mode,

        @Schema(requiredMode = REQUIRED) Origin origin,

        @ArraySchema(
                minItems = 1,
                maxItems = MOST_CHANGES,
                arraySchema = @Schema(description = "The schemes to add or change.", requiredMode = REQUIRED))
        List<ChangeSetItem> changes) {

    public static final String CHECK_ONLY = "check-only";
    public static final String SAVE = "save";
    public static final List<String> MODES = List.of(CHECK_ONLY, SAVE);

    /** The most schemes one set can hold. */
    public static final int MOST_CHANGES = 1000;
}
