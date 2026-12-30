package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * The fixed lists, in the format the API publishes. Each property is named after the property of a scheme it
 * gives the values for, where there is one.
 */
@Schema(
        description =
                "The fixed lists that the values in a scheme come from. Each list is in order of name. "
                        + "`areaGroups` is the exception: it is for finding local authorities, and a scheme cannot have a group.")
public record Lists(
        @Schema(description = "The values a scheme's `type` can have.", requiredMode = REQUIRED)
        List<ListValue> fundingTypes,

        @Schema(description = "The values a scheme's `status` can have.", requiredMode = REQUIRED)
        List<ListValue> statuses,

        @Schema(
                description = "How a scheme was found, for example a flagship national scheme. Held for each "
                        + "scheme, but not part of the published format of a scheme.",
                requiredMode = REQUIRED)
        List<ListValue> sourceTypes,

        @Schema(requiredMode = REQUIRED) List<ListValue> sectors,

        @Schema(requiredMode = REQUIRED) List<ListValue> purposes,

        @Schema(requiredMode = REQUIRED) List<ListValue> businessStages,

        @Schema(requiredMode = REQUIRED) List<ListValue> legalStructures,

        @Schema(requiredMode = REQUIRED) List<ListValue> spendTypes,

        @Schema(description = "The values a scheme's `supportSpeed` can have.", requiredMode = REQUIRED)
        List<ListValue> supportSpeeds,

        @Schema(
                description = "Countries first, then regions, counties and local authorities, each in order of "
                        + "name. A scheme gives its countries and regions by name and its local authorities by "
                        + "code. A scheme for a county is published as the districts in it.",
                requiredMode = REQUIRED)
        List<AreaValue> areas,

        @Schema(
                description =
                        "Combined authorities and metropolitan counties, each with the local authorities in it, in "
                                + "order of name. They are for finding the local authorities a name stands for, and are not "
                                + "values a scheme can have.",
                requiredMode = REQUIRED)
        List<AreaGroup> areaGroups) {}
