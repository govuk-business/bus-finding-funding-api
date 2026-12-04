package uk.gov.business.fundingdata.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import uk.gov.business.fundingdata.constants.Roles

const val TOKEN_SECURITY_SCHEME = "token"

/**
 * The parts of the OpenAPI specification that are not produced from the endpoints. The specification is
 * published at `/openapi.json` and shown at `/docs`.
 */
@Configuration
class OpenApiConfiguration(
  @param:Value("\${info.app.build-number}") private val buildNumber: String,
) {
  @Bean
  fun openApi(): OpenAPI = OpenAPI()
    .info(
      Info()
        .title("Funding data API")
        .version(buildNumber)
        .summary("Funding schemes that businesses can apply for: loans, grants and equity investment.")
        .description(
          """
          A proof of concept for GOV.UK Business. It holds pilot data from the One Platform schema workbook, which is still being checked, so check the details with the provider before relying on them.

          You need a token to read the schemes. Send it in the `Authorization` header, as the word `Bearer` followed by the token. For now, tokens are only given to GOV.UK Business services. You can only read data. The client that asked for a response can cache it for 5 minutes.

          New optional fields may be added to version 1 without notice, so ignore any field you do not recognise. Changes that would break existing clients will be made in a new version.
          """.trimIndent(),
        ),
    )
    .components(
      Components().addSecuritySchemes(
        TOKEN_SECURITY_SCHEME,
        SecurityScheme()
          .type(SecurityScheme.Type.HTTP)
          .scheme("bearer")
          .bearerFormat("JWT")
          .description("A token given to your service by the GOV.UK Business team, with the role ${Roles.READ}."),
      ),
    )
}
