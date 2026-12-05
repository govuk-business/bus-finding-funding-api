package uk.gov.business.fundingdata.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

@Schema(description = "How much a business can get, in pounds")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Amount(
        @Schema(minimum = "0") @Nullable Long min,
        @Schema(minimum = "0") @Nullable Long max) {}
