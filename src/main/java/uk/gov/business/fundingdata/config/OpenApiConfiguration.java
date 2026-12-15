package uk.gov.business.fundingdata.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.JsonSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.dto.NewScheme;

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

            You need a token. Send it in the `Authorization` header, as the word `Bearer` followed by the token. For now, tokens are only given to GOV.UK Business services. A token with the role `FUNDING_DATA__RO` can read the schemes. A token with the role `FUNDING_DATA__RW` can also add them and read their history. The client that asked for a scheme can cache it for 5 minutes.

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

            var newScheme = specification.getComponents().getSchemas().get(NewScheme.class.getSimpleName());
            newScheme.addAllOfItem(object(Map.of(
                    "areas", orNothing(closed("Areas")), "amount", orNothing(amount), "eligibility", eligibility)));
            newScheme.setUnevaluatedProperties(NOTHING_ELSE);
        };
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
                                                        + " to read and change.")));
    }
}
