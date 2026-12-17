package uk.gov.business.fundingdata.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/**
 * Describes a change to a scheme, for the specification. As with {@link NewScheme}, a request is not read into
 * this. {@code OpenApiConfiguration} adds {@code origin}, which can be left out here.
 */
@Schema(
        description = "A scheme to change. The published format, with what the API holds but does not publish. "
                + "`origin` can be left out or `null`, and is then kept as it is.",
        allOf = Scheme.class)
public record ChangedScheme(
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
