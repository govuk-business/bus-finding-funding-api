package uk.gov.business.fundingdata.resource

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.reactive.server.WebTestClient
import tools.jackson.databind.json.JsonMapper
import uk.gov.business.fundingdata.helper.JwtAuthorisationHelper
import uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.createJwt
import uk.gov.business.fundingdata.integration.IntegrationTestBase
import java.time.Duration

/**
 * The files in `src/test/resources/expected` are the TypeScript API's responses for the same example
 * schemes, so these tests check this API publishes exactly what that one does.
 */
@DisplayName("Scheme resource")
class SchemeResourceTest : IntegrationTestBase() {
  @Autowired
  private lateinit var jsonMapper: JsonMapper

  private fun get(uri: String): WebTestClient.ResponseSpec =
    webTestClient.get().uri(uri).headers(setAuthorisation()).exchange()

  private fun WebTestClient.ResponseSpec.expectProblem(status: Int, title: String): WebTestClient.BodyContentSpec =
    expectStatus().isEqualTo(status)
      .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
      .expectBody()
      .jsonPath("type").isEqualTo("about:blank")
      .jsonPath("title").isEqualTo(title)
      .jsonPath("status").isEqualTo(status)

  // The checks every protected endpoint must pass.
  private fun assertSecured(uri: String) {
    fun withToken(token: String) = webTestClient.get().uri(uri).headers { it.setBearerAuth(token) }.exchange()

    // No token
    webTestClient.get().uri(uri).exchange()
      .expectHeader().valueEquals("WWW-Authenticate", "Bearer")
      .expectHeader().valueEquals("Cache-Control", "no-store")
      .expectProblem(401, "Token required")
      .jsonPath(
        "detail",
      ).isEqualTo("Send your token in the Authorization header, as the word Bearer followed by the token")

    // A valid token without the role
    withToken(createJwt(roles = emptyList())).expectProblem(403, "Not allowed")
    withToken(createJwt(roles = listOf("BANANAS"))).expectProblem(403, "Not allowed")

    // Tokens that are not valid
    for (token in listOf(
      createJwt(expiresIn = Duration.ofMinutes(-5)),
      createJwt(expiresIn = null),
      createJwt(privateKey = JwtAuthorisationHelper.unknownKey),
      createJwt(issuer = "someone-else"),
      createJwt(audience = "another-api"),
      "not-a-token",
    )) {
      withToken(token)
        .expectHeader().valueEquals("WWW-Authenticate", "Bearer error=\"invalid_token\"")
        .expectProblem(401, "Token not recognised")
    }

    // Not sent as a Bearer token
    webTestClient.get().uri(uri).header("Authorization", "Basic ${createJwt()}").exchange()
      .expectProblem(401, "Token not recognised")
  }

  @DisplayName("GET /v1/schemes")
  @Nested
  inner class GetSchemes {
    @DisplayName("is secured")
    @Nested
    inner class Security {
      @Test
      fun `by token and role`() {
        assertSecured("/v1/schemes")
        assertSecured("/v1/schemes?type=loan")
      }

      @Test
      fun `a role can be given with or without the ROLE_ prefix`() {
        webTestClient.get().uri("/v1/schemes").headers(setAuthorisation(listOf("ROLE_FUNDING_DATA__RO"))).exchange()
          .expectStatus().isOk
      }
    }

    @DisplayName("validates requests")
    @Nested
    inner class Validation {
      @Test
      fun `a filter that is not recognised is an error, not ignored`() {
        get("/v1/schemes?secter=manufacturing")
          .expectProblem(400, "Unknown filter")
          .json(resource("/expected/problem-unknown-filter.json"), JsonCompareMode.STRICT)
      }

      @Test
      fun `a type that is not on the list is an error`() {
        get("/v1/schemes?type=mortgage")
          .expectProblem(400, "Invalid type")
          .json(resource("/expected/problem-invalid-type.json"), JsonCompareMode.STRICT)
      }

      @Test
      fun `a value is not split at commas`() {
        get("/v1/schemes?type=loan,grant")
          .expectProblem(400, "Invalid type")
          .jsonPath("detail").isEqualTo("type must be one of loan, grant, equity. Not recognised: loan,grant")
      }

      @Test
      fun `only reading is allowed`() {
        webTestClient.post().uri("/v1/schemes").headers(setAuthorisation()).bodyValue("{}").exchange()
          .expectHeader().valueEquals("Allow", "GET")
          .expectProblem(405, "Method not allowed")
      }
    }

    @DisplayName("works")
    @Nested
    inner class HappyPath {
      @Test
      fun `every scheme is listed, exactly as the current API lists them`() {
        get("/v1/schemes")
          .expectStatus().isOk
          .expectHeader().contentType(MediaType.APPLICATION_JSON)
          .expectBody().json(resource("/expected/schemes.json"), JsonCompareMode.STRICT)
      }

      @Test
      fun `schemes can be filtered by type, sector and purpose, as the current API filters them`() {
        for ((query, expected) in mapOf(
          "type=grant" to "schemes-type-grant.json",
          "type=loan&type=equity" to "schemes-type-loan-equity.json",
          "purpose=premises" to "schemes-purpose-premises.json",
          "sector=manufacturing&purpose=equipment" to "schemes-sector-manufacturing-purpose-equipment.json",
        )) {
          get("/v1/schemes?$query")
            .expectStatus().isOk
            .expectBody().json(resource("/expected/$expected"), JsonCompareMode.STRICT)
        }
      }

      @Test
      fun `a filter with no value is ignored`() {
        get("/v1/schemes?type=&sector=")
          .expectStatus().isOk
          .expectBody().json(resource("/expected/schemes.json"), JsonCompareMode.STRICT)
      }

      @Test
      fun `the list says when no scheme in it is made up`() {
        jdbcClient.sql("update schemes set example = false").update()

        get("/v1/schemes").expectBody().jsonPath("example").isEqualTo(false)
      }
    }
  }

  @DisplayName("GET /v1/schemes/{id}")
  @Nested
  inner class GetScheme {
    @DisplayName("is secured")
    @Nested
    inner class Security {
      @Test
      fun `by token and role`() {
        assertSecured("/v1/schemes/example-growth-loan")
        // Whether a scheme exists is not shown to a caller without a token.
        assertSecured("/v1/schemes/no-such-scheme")
      }
    }

    @DisplayName("validates requests")
    @Nested
    inner class Validation {
      @Test
      fun `a scheme that does not exist is reported, as the current API reports it`() {
        get("/v1/schemes/no-such-scheme")
          .expectProblem(404, "Scheme not found")
          .json(resource("/expected/problem-scheme-not-found.json"), JsonCompareMode.STRICT)
      }

      @Test
      fun `a path that does not exist is reported`() {
        get("/v1/nothing-here").expectProblem(404, "Not found")
      }
    }

    @DisplayName("works")
    @Nested
    inner class HappyPath {
      @Test
      fun `every scheme can be read by its identifier, exactly as the current API publishes it`() {
        val schemes = jsonMapper.readTree(resource("/expected/schemes.json")).get("schemes")

        for (scheme in schemes) {
          get("/v1/schemes/${scheme.get("id").asString()}")
            .expectStatus().isOk
            .expectHeader().valueEquals("Cache-Control", "private, max-age=300")
            .expectBody().json(scheme.toString(), JsonCompareMode.STRICT)
        }
      }
    }
  }
}
