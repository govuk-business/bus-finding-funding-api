package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Every version of a scheme, newest first")
public record SchemeHistory(
        @Schema(description = "The scheme's identifier.", requiredMode = REQUIRED)
        String id,

        @Schema(description = "How many versions there are.", minimum = "0", requiredMode = REQUIRED)
        int count,

        @Schema(requiredMode = REQUIRED) List<SchemeVersion> versions) {}
