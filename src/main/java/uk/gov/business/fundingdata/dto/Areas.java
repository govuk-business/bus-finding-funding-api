package uk.gov.business.fundingdata.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jspecify.annotations.Nullable;

@Schema(description = "Where a scheme is available")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Areas(
        @Schema(example = "[\"England\", \"Scotland\", \"Wales\"]") @Nullable List<String> countries,

        @Schema(example = "[\"North West\"]") @Nullable List<String> regions,

        @Schema(description = "Office for National Statistics (GSS) codes.", example = "[\"E08000003\"]") @Nullable List<String> localAuthorities) {}
