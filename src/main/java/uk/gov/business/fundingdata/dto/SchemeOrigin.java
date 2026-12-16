package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

@Schema(description = "A scheme, its version, and what is held about it but not published")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SchemeOrigin(
        @Schema(description = "The scheme's identifier.", requiredMode = REQUIRED)
        String id,

        @Schema(requiredMode = REQUIRED) String name,

        @Schema(description = "As in the published format.", requiredMode = REQUIRED)
        String status,

        @Schema(
                description =
                        "The number of the newest version in the scheme's history. It is 0 only for a scheme that "
                                + "was put in the database by hand and has no history.",
                minimum = "0",
                requiredMode = REQUIRED)
        int version,

        @Schema(requiredMode = REQUIRED) Origin origin,

        @Schema(description = "How the scheme was found, from `sourceTypes` in `GET /v1/lists`.") @Nullable String sourceType,

        @Schema(description = "Who last checked the details with the provider.") @Nullable String checkedBy) {}
