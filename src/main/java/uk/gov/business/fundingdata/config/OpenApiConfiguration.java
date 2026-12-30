package uk.gov.business.fundingdata.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Discriminator;
import io.swagger.v3.oas.models.media.JsonSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import uk.gov.business.fundingdata.constants.FundingType;
import uk.gov.business.fundingdata.constants.OriginKind;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.dto.ChangeSet;
import uk.gov.business.fundingdata.dto.ChangedScheme;
import uk.gov.business.fundingdata.dto.NewScheme;
import uk.gov.business.fundingdata.dto.Origin;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.dto.SchemeInSet;

/**
 * The parts of the OpenAPI specification that are not produced from the endpoints. The specification is
 * published at {@code /openapi.json} and shown at {@code /docs}.
 */
@Configuration
public class OpenApiConfiguration {

    /** The name the specification gives to the way a client proves who it is. Endpoints refer to it. */
    public static final String TOKEN_SECURITY_SCHEME = "token";

    private static final Schema<?> NOTHING_ELSE = new JsonSchema().booleanSchemaValue(false);
    private static final BigDecimal LARGEST_AMOUNT = BigDecimal.valueOf(Integer.MAX_VALUE);

    private static final String DESCRIPTION = """
            A proof of concept for GOV.UK Business. It holds pilot data from the One Platform schema workbook, which is still being checked, so check the details with the provider before relying on them.

            You need a token. Send it in the `Authorization` header, as the word `Bearer` followed by the token. For now, tokens are only given to GOV.UK Business services. A token with the role `FUNDING_DATA__RO` can read the schemes. A token with the role `FUNDING_DATA__RW` can also add and change them, and read their history and where they came from. A token with the role `FUNDING_DATA__PAGE_UNCHANGED__RW` can read the schemes, and record that the page of one has not changed. The client that asked for a scheme can cache it for 5 minutes.

            New optional fields may be added to version 1 without notice, so ignore any field you do not recognise. Changes that would break existing clients will be made in a new version.""";

    /**
     * Adds null to the allowed values of each property that may be missing. Without it the specification
     * contradicts itself: the type allows null and the list of values does not.
     */
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    public GlobalOpenApiCustomizer allowNullInListsOfValues() {
        return specification -> {
            for (Schema<?> schema : specification.getComponents().getSchemas().values()) {
                if (schema.getProperties() != null) {
                    for (Schema<?> property : schema.getProperties().values()) {
                        allowNull(property);
                    }
                }
            }
        };
    }

    /**
     * Describes a scheme that is sent more closely than one that is read. The API refuses a property it does not
     * know, in the scheme, its areas and its amount, and sets limits on the amount and the eligibility. What is
     * read stays open, because properties may be added to it.
     */
    @Bean
    public GlobalOpenApiCustomizer limitsOnWhatIsSent() {
        return specification -> {
            var amount = closed("Amount");
            amount.addAllOfItem(object(Map.of(
                    "min",
                    wholeNumber().maximum(LARGEST_AMOUNT),
                    "max",
                    wholeNumber().maximum(LARGEST_AMOUNT))));
            var eligibility = ofType("array");
            eligibility.minItems(1).maxItems(NewScheme.MOST_STATEMENTS);

            var schemas = specification.getComponents().getSchemas();
            Map<String, Map<String, Schema<?>>> origins = Map.of(
                    NewScheme.class.getSimpleName(), Map.of("origin", closed("Origin")),
                    ChangedScheme.class.getSimpleName(), Map.of("origin", orNothing(closed("Origin"))),
                    // The set has the origin.
                    SchemeInSet.class.getSimpleName(), Map.of());
            origins.forEach((name, origin) -> {
                var properties = new TreeMap<String, Schema<?>>(origin);
                properties.put("areas", orNothing(closed("Areas")));
                properties.put("amount", orNothing(amount));
                properties.put("eligibility", eligibility);
                var sent = schemas.get(name);
                sent.addAllOfItem(object(properties));
                sent.setUnevaluatedProperties(NOTHING_ELSE);
            });
            schemas.get(ChangeSet.class.getSimpleName()).addProperty("origin", closed("WorkbookOrigin"));
        };
    }

    /** The name of the mark on a property of a scheme that only a scheme of one type can have. */
    public static final String FOR_TYPE = "x-for-type";

    /**
     * Marks each property of a scheme that only a scheme of one type can have with that type, so that a service can
     * check a scheme before it is sent. It is the rule the API refuses a scheme by.
     */
    @Bean
    public GlobalOpenApiCustomizer typeOfEachDetail() {
        return specification -> {
            Schema<?> scheme = specification.getComponents().getSchemas().get(Scheme.class.getSimpleName());
            for (FundingType type : FundingType.values()) {
                for (String detail : type.getDetails()) {
                    Schema<?> property = Objects.requireNonNull(
                            scheme.getProperties().get(detail), "A scheme has no property " + detail);
                    property.addExtension(FOR_TYPE, type.getCode());
                }
            }
        };
    }

    /** Describes an origin as one of three kinds, because only a scheme entered by hand has no reference. */
    @Bean
    public GlobalOpenApiCustomizer kindsOfOrigin() {
        return specification -> {
            var schemas = specification.getComponents().getSchemas();
            schemas.put(
                    "WorkbookOrigin",
                    origin(OriginKind.WORKBOOK, "Loaded from a workbook through the Funding admin.")
                            .addProperty(
                                    "reference",
                                    reference(
                                                    "A name for the workbook that stays the same from one upload to the next. "
                                                            + "Every scheme from the workbook has the same one. No space at the start or end.")
                                            .example("one-platform-workbook"))
                            .addRequiredItem("reference"));
            schemas.put(
                    "ValidatorOrigin",
                    origin(OriginKind.VALIDATOR, "Read from a funding page by the validator, and approved by a person.")
                            .addProperty(
                                    "reference",
                                    reference(
                                                    "The address of the page when it was read. If the page moves, change the "
                                                            + "scheme's `url`. The origin stays as a record of where it was found. No space at the start or end.")
                                            .example("https://www.example.org/growth-loan"))
                            .addRequiredItem("reference"));
            schemas.put(
                    "HandOrigin",
                    origin(OriginKind.ENTERED_BY_HAND, "Typed into the Funding admin.")
                            .addProperty(
                                    "reference",
                                    ofType("null")
                                            .description("There is none. `null` means the same as leaving it out.")));

            var kinds = new Discriminator().propertyName("kind");
            var origin = new JsonSchema()
                    .description(
                            "Where a scheme came from. It is set when the scheme is added and never changes, even if "
                                    + "the page it came from moves. It is not part of the published format. It is not the same "
                                    + "as `sourceType`.");
            Map.of(
                            OriginKind.WORKBOOK, "WorkbookOrigin",
                            OriginKind.VALIDATOR, "ValidatorOrigin",
                            OriginKind.ENTERED_BY_HAND, "HandOrigin")
                    .entrySet()
                    .stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(kind -> {
                        var reference = "#/components/schemas/" + kind.getValue();
                        origin.addOneOfItem(new JsonSchema().$ref(reference));
                        kinds.mapping(kind.getKey().getCode(), reference);
                    });
            origin.setDiscriminator(kinds);
            schemas.put(Origin.class.getSimpleName(), origin);
        };
    }

    private static Schema<?> origin(OriginKind kind, String description) {
        var schema = ofType("object").description(description);
        var code = new JsonSchema();
        code.types(new LinkedHashSet<>(List.of("string")));
        code.setEnum(List.of(kind.getCode()));
        return schema.addProperty("kind", code).addRequiredItem("kind");
    }

    private static Schema<?> reference(String description) {
        return ofType("string").minLength(1).maxLength(Origin.LONGEST_REFERENCE).description(description);
    }

    private static Schema<?> closed(String name) {
        var schema = new JsonSchema();
        schema.addAllOfItem(new JsonSchema().$ref("#/components/schemas/" + name));
        schema.setUnevaluatedProperties(NOTHING_ELSE);
        return schema;
    }

    private static Schema<?> orNothing(Schema<?> schema) {
        return new JsonSchema().addOneOfItem(schema).addOneOfItem(ofType("null"));
    }

    private static Schema<?> wholeNumber() {
        return ofType("integer").types(new LinkedHashSet<>(List.of("integer", "null")));
    }

    private static Schema<?> object(Map<String, Schema<?>> properties) {
        var schema = ofType("object");
        new TreeMap<>(properties).forEach(schema::addProperty);
        return schema;
    }

    private static Schema<?> ofType(String type) {
        return new JsonSchema().types(new LinkedHashSet<>(List.of(type)));
    }

    private static <T> void allowNull(Schema<T> property) {
        boolean mayBeMissing =
                property.getTypes() != null && property.getTypes().contains("null");
        if (mayBeMissing && property.getEnum() != null && !property.getEnum().contains(null)) {
            var values = new ArrayList<T>(property.getEnum());
            values.add(null);
            property.setEnum(values);
        }
    }

    @Bean
    public OpenAPI openApi(@Value("${info.app.build-number}") String buildNumber) {
        return new OpenAPI()
                .info(new Info()
                        .title("Funding data API")
                        .version(buildNumber)
                        .summary("Funding schemes that businesses can apply for: loans, grants and equity investment.")
                        .description(DESCRIPTION))
                .components(new Components()
                        .addSecuritySchemes(
                                TOKEN_SECURITY_SCHEME,
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT")
                                        .description(
                                                "A token given to your service by the GOV.UK Business team, with the "
                                                        + "role " + Roles.READ + " to read, or " + Roles.WRITE
                                                        + " to read and change, or " + Roles.PAGE_UNCHANGED
                                                        + " to read and to record that a page has not changed.")));
    }
}
