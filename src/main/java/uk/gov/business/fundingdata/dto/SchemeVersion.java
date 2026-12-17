package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One version of a scheme, and the change that made it.
 *
 * <p>The scheme is a map of its properties and not a {@link Scheme}, so that it is shown exactly as it was published, even if the
 * published format has changed since.
 */
@Schema(description = "One version of a scheme, and the change that made it")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SchemeVersion(
        @Schema(
                description = "The version this change made. The first is 1. The same number as the `ETag` it had.",
                minimum = "1",
                requiredMode = REQUIRED)
        int version,

        @Schema(
                description = "loaded: put in the database by an import and not through the API. added: added through "
                        + "the API. changed: any other change, including opening a closed scheme again. closed: the "
                        + "status changed to closed-cyclical or closed-permanent.",
                allowableValues = {"loaded", "added", "changed", "closed"},
                requiredMode = REQUIRED)
        String change,

        @Schema(description = "When the change was recorded.", requiredMode = REQUIRED)
        Instant changedAt,

        @Schema(description = "The client the token was issued to. Left out for `loaded`.", example = "funding-admin")
        @Nullable String service,

        @Schema(description = "The identifier of the token that made the change. Left out for `loaded`.") @Nullable String tokenId,

        @Schema(
                description =
                        "The work email address sent in `X-Changed-By`. Left out for `loaded`, when the API "
                                + "does not record who made each change, and once it has been removed, two years after the change.",
                format = "email",
                example = "sam.jones@dsit.gov.uk")
        @Nullable String person,

        @Schema(description = "The set of changes this was saved in, if any.") @Nullable UUID changeSetId,

        @Schema(description = "How the scheme was found, after this change.") @Nullable String sourceType,

        @Schema(
                description =
                        "Who last checked the details with the provider, after this change. Left out when the API does not "
                                + "record who made each change, and once it has been removed, two years after the change.")
        @Nullable String checkedBy,

        @Schema(
                implementation = Object.class,
                types = "object",
                description = "The scheme as it was published after this change. It has the format of `Scheme` at that "
                        + "time, which may not be the format now.",
                additionalProperties = Schema.AdditionalPropertiesValue.TRUE,
                requiredMode = REQUIRED)
        Map<String, @Nullable Object> scheme) {}
