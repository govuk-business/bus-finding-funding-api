package uk.gov.business.fundingdata.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.JsonSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.ArrayList;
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

    private static final String DESCRIPTION = """
            A proof of concept for GOV.UK Business. It holds pilot data from the One Platform schema workbook, which is still being checked, so check the details with the provider before relying on them.

            You need a token. Send it in the `Authorization` header, as the word `Bearer` followed by the token. For now, tokens are only given to GOV.UK Business services. A token with the role `FUNDING_DATA__RO` can read the schemes. A token with the role `FUNDING_DATA__RW` can also add them. The client that asked for a scheme can cache it for 5 minutes.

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

    /** Says that a scheme that is sent can have no property but those described, which the API checks. */
    @Bean
    public GlobalOpenApiCustomizer refuseUnknownProperties() {
        return specification -> specification
                .getComponents()
                .getSchemas()
                .get(NewScheme.class.getSimpleName())
                .setUnevaluatedProperties(new JsonSchema().booleanSchemaValue(false));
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
