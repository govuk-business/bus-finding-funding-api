package uk.gov.business.fundingdata.config

import jakarta.servlet.http.HttpServletResponse
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtIssuerValidator
import org.springframework.security.oauth2.jwt.JwtTimestampValidator
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.access.AccessDeniedHandler
import tools.jackson.databind.json.JsonMapper
import uk.gov.business.fundingdata.dto.Problem
import uk.gov.business.fundingdata.resource.ApiExceptionHandler

/**
 * Every request needs a valid token, apart from the open paths listed here. Each endpoint then states the
 * role it needs with `@PreAuthorize`, and a test fails if one does not.
 */
@Configuration
@ConditionalOnWebApplication
@EnableMethodSecurity
class ResourceServerConfiguration(
  private val jsonMapper: JsonMapper,
) {
  @Bean
  fun securityFilterChain(http: HttpSecurity, tokenRolesConverter: TokenRolesConverter): SecurityFilterChain {
    http {
      // The API keeps no sessions and has no forms, so there is nothing for these to protect.
      csrf { disable() }
      sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
      authorizeHttpRequests {
        OPEN_PATHS.forEach { authorize(it, permitAll) }
        authorize(anyRequest, authenticated)
      }
      oauth2ResourceServer {
        jwt { jwtAuthenticationConverter = tokenRolesConverter }
        authenticationEntryPoint = unauthorised()
        accessDeniedHandler = forbidden()
      }
      exceptionHandling {
        authenticationEntryPoint = unauthorised()
        accessDeniedHandler = forbidden()
      }
    }
    return http.build()
  }

  /**
   * Checks a token's signature against our public key, then that it has not expired, was issued by us and is
   * for this API.
   *
   * This will change when tokens come from an AWS managed service. Such a service publishes its keys at an
   * address and replaces them from time to time, so the key will be fetched, not held in a setting. The
   * audience check will need looking at again too: not every service puts an audience in its tokens.
   */
  @Bean
  fun jwtDecoder(properties: TokenProperties): JwtDecoder = NimbusJwtDecoder.withPublicKey(
    properties.rsaPublicKey(),
  ).signatureAlgorithm(SignatureAlgorithm.RS256).build().apply {
    setJwtValidator(
      DelegatingOAuth2TokenValidator(
        JwtTimestampValidator(),
        JwtIssuerValidator(properties.issuer),
        claimValidator("A token must have an expiry time") { it.expiresAt != null },
        claimValidator("The token is not for this API") { it.audience.orEmpty().contains(properties.audience) },
      ),
    )
  }

  private fun claimValidator(description: String, valid: (Jwt) -> Boolean) = OAuth2TokenValidator<Jwt> { jwt ->
    if (valid(jwt)) {
      OAuth2TokenValidatorResult.success()
    } else {
      OAuth2TokenValidatorResult.failure(OAuth2Error("invalid_token", description, null))
    }
  }

  // No token, or one that is not valid: status 401, with the header that says a Bearer token is needed.
  // The header is set here, as the TypeScript API sets it. Spring Security's own would also point clients
  // to a page of details about this API's token issuer, which there is not one of yet.
  private fun unauthorised() = AuthenticationEntryPoint { request, response, _ ->
    val missing = request.getHeader(HttpHeaders.AUTHORIZATION).isNullOrBlank()

    response.status = HttpStatus.UNAUTHORIZED.value()
    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, if (missing) "Bearer" else "Bearer error=\"invalid_token\"")
    write(
      response,
      if (missing) {
        Problem(
          HttpStatus.UNAUTHORIZED,
          "Token required",
          "Send your token in the Authorization header, as the word Bearer followed by the token",
        )
      } else {
        Problem(HttpStatus.UNAUTHORIZED, "Token not recognised")
      },
    )
  }

  private fun forbidden() = AccessDeniedHandler { _, response, _ ->
    response.status = HttpStatus.FORBIDDEN.value()
    write(
      response,
      Problem(HttpStatus.FORBIDDEN, ApiExceptionHandler.FORBIDDEN_TITLE, ApiExceptionHandler.FORBIDDEN_DETAIL),
    )
  }

  private fun write(response: HttpServletResponse, problem: Problem) {
    response.contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
    response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store")
    jsonMapper.writeValue(response.outputStream, problem)
  }

  companion object {
    /** The paths that need no token: the health check, build details, the specification and its documentation. */
    val OPEN_PATHS = listOf(
      "/",
      "/robots.txt",
      "/health/**",
      "/info",
      "/openapi.json",
      "/openapi.json/**",
      "/docs",
      "/swagger-ui/**",
    )
  }
}
