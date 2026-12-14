package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "One value on a fixed list")
public record ListValue(
        @Schema(description = "The value as a scheme holds it.", example = "manufacturing", requiredMode = REQUIRED)
        String code,

        @Schema(description = "The name to show to people.", example = "Manufacturing", requiredMode = REQUIRED)
        String name) {}
