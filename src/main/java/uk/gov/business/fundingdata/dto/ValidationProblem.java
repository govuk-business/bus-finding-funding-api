package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;

@Schema(description = "An error, in the format set out in RFC 9457, with a list of every problem found.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ValidationProblem(
        @Schema(example = "about:blank", requiredMode = REQUIRED)
        String type,

        @Schema(
                description = "A short summary of the problem",
                example = "The scheme has problems",
                requiredMode = REQUIRED)
        String title,

        @Schema(description = "The HTTP status code", example = "400", requiredMode = REQUIRED)
        int status,

        @Schema(description = "More about this occurrence of the problem") @Nullable String detail,

        @Schema(
                description = "Every problem found. Left out when the problem is not in the data sent, or when the "
                        + "request could not be read at all, for example because it is not valid JSON.")
        @Nullable List<ProblemError> errors) {

    public ValidationProblem(HttpStatus status, String title, String detail, List<ProblemError> errors) {
        this("about:blank", title, status.value(), detail, errors);
    }
}
