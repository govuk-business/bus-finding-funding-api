package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "A list of funding schemes")
public record SchemeList(
        @Schema(description = "True if any scheme in the list is made up for testing.", requiredMode = REQUIRED)
        boolean example,

        @Schema(description = "How many schemes are in the list.", minimum = "0", requiredMode = REQUIRED)
        int count,

        @Schema(requiredMode = REQUIRED) List<Scheme> schemes) {}
