package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

@Schema(description = "One problem with the data sent.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProblemError(
        @Schema(
                description = "Where the problem is, as a JSON Pointer (RFC 6901) into the request body. Left out "
                        + "when the problem is with the whole request.",
                example = "/amount/min")
        @Nullable String pointer,

        @Schema(
                description = "What kind of problem it is, for a service that shows its own message. More codes may "
                        + "be added, so show `detail` for a code you do not recognise. The codes are: `required`, "
                        + "`empty`, `wrong-type`, `pattern`, `not-on-list`, `duplicate`, `unknown-property`, "
                        + "`only-for-type`, `too-many`, `min-above-max`, `out-of-range`, `https-only`, `date-order`, "
                        + "`unknown-scheme`, `id-mismatch`, `type-change` and `origin-change`.",
                example = "min-above-max",
                requiredMode = REQUIRED)
        String code,

        @Schema(
                description = "What is wrong, in words that can be shown to the person who sent it.",
                example = "The lowest amount is more than the highest amount.",
                requiredMode = REQUIRED)
        String detail) {}
