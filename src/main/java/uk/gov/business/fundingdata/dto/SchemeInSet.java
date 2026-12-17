package uk.gov.business.fundingdata.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/** Describes a scheme in a {@link ChangeSet}, for the specification. */
@Schema(
        description = "A scheme in a set of changes. It has no `origin`, because the set has one.",
        allOf = Scheme.class)
public record SchemeInSet(
        @Schema(
                types = {"string", "null"},
                description =
                        "How the scheme was found, from `sourceTypes` in `GET /v1/lists`. Held but not published. "
                                + "Kept as it is when left out, and cleared by `null`.",
                example = "flagship-national")
        @Nullable String sourceType,

        @Schema(
                types = {"string", "null"},
                description =
                        "Who last checked the details with the provider. Held but not published. Kept as it is when "
                                + "left out, and cleared by `null`. Not kept when the API does not record who made each change, "
                                + "as on Heroku.")
        @Nullable String checkedBy) {}
