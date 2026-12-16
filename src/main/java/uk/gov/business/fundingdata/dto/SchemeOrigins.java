package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Schemes and where they came from, in order of identifier")
public record SchemeOrigins(
        @Schema(description = "How many schemes are in the list.", minimum = "0", requiredMode = REQUIRED)
        int count,

        @Schema(requiredMode = REQUIRED) List<SchemeOrigin> schemes) {}
