package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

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
        @Schema(requiredMode = REQUIRED) Origin origin,

        @Schema(
                // Said here because the setting that adds it for Scheme does not reach a schema made of others
                types = {"string", "null"},
                description =
                        "How the scheme was found, from `sourceTypes` in `GET /v1/lists`. Held but not published.",
                example = "flagship-national")
        @Nullable String sourceType,

        @Schema(
                types = {"string", "null"},
                description =
                        "Who last checked the details with the provider. Held but not published. Not kept when the API "
                                + "does not record who made each change, as on Heroku.")
        @Nullable String checkedBy) {

    /**
     * The most statements a scheme's eligibility can have. It is far more than any scheme has. The database numbers
     * the statements, and can count only so far.
     */
    public static final int MOST_STATEMENTS = 100;
}
