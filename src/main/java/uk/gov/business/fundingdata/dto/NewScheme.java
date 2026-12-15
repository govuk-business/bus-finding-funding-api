package uk.gov.business.fundingdata.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/**
 * Describes a scheme to add, for the specification. A request is not read into this: {@code SchemeChecker}
 * reads it one property at a time, so that it can report every problem and not only the first.
 */
@Schema(
        description = "A scheme to add. The published format, with what the API holds but does not publish.",
        allOf = Scheme.class)
public record NewScheme(
        @Schema(
                description =
                        "How the scheme was found, from `sourceTypes` in `GET /v1/lists`. Held but not " + "published.",
                example = "flagship-national")
        @Nullable String sourceType,

        @Schema(description = "Who last checked the details with the provider. Held but not published.") @Nullable String checkedBy) {}
