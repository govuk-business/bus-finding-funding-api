package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;

/**
 * Describes what is sent when a scheme's page was read and had not changed, for the specification. As with
 * {@link NewScheme}, a request is not read into this.
 */
@Schema(
        description = "A page that was read and had not changed since the time before.",
        additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record PageUnchanged(
        @Schema(
                description =
                        "The page that was read: the scheme's `url`, exactly as it is published. It is refused if the "
                                + "scheme now has another.",
                format = "uri",
                requiredMode = REQUIRED)
        String url,

        @Schema(
                description = "The day it was read, in the United Kingdom. Not in the future, and not before the "
                        + "`pageUnchangedOn` the scheme has.",
                requiredMode = REQUIRED)
        LocalDate unchangedOn) {}
