package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jspecify.annotations.Nullable;

@Schema(description = "An area a scheme can be available in")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AreaValue(
        @Schema(
                description = "The Office for National Statistics (GSS) code.",
                example = "E10000003",
                requiredMode = REQUIRED)
        String code,

        @Schema(example = "Cambridgeshire", requiredMode = REQUIRED)
        String name,

        @Schema(
                allowableValues = {"country", "region", "county", "local-authority"},
                example = "county",
                requiredMode = REQUIRED)
        String level,

        @Schema(
                description = "For a county, the codes of the districts in it. Left out for every other area.",
                example = "[\"E07000008\", \"E07000009\"]")
        @Nullable List<String> districts) {}
