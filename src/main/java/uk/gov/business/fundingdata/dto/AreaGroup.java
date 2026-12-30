package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(
        description = "A group of local authorities that people know by one name. A scheme cannot be sent with one: "
                + "send the local authorities in it.")
public record AreaGroup(
        @Schema(
                description = "The Office for National Statistics (GSS) code.",
                example = "E47000002",
                requiredMode = REQUIRED)
        String code,

        @Schema(
                description = "The name, without the kind of group. It can be the same as the name of an area, or of a "
                        + "group of the other kind, that covers different places.",
                example = "South Yorkshire",
                requiredMode = REQUIRED)
        String name,

        @Schema(
                allowableValues = {"combined-authority", "metropolitan-county"},
                example = "combined-authority",
                requiredMode = REQUIRED)
        String kind,

        @Schema(
                description = "The codes of the local authorities in it. Each is in `areas`.",
                example = "[\"E08000017\", \"E08000018\", \"E08000038\", \"E08000039\"]",
                requiredMode = REQUIRED)
        List<String> localAuthorities) {}
