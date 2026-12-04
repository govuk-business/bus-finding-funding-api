package uk.gov.business.fundingdata.resource

import org.assertj.core.api.Assertions.assertThat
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

  // The identifiers of the schemes a list request returns.
  private fun ids(query: String): List<String> {
    val body = get("/v1/schemes?$query").expectStatus().isOk.expectBody(String::class.java).returnResult().responseBody
    return jsonMapper.readTree(body).get("schemes").toList().map { it.get("id").asString() }
  }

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
      fun `a response format the API does not have is refused`() {
        webTestClient.get().uri("/v1/schemes").headers(setAuthorisation()).accept(MediaType.TEXT_HTML).exchange()
          .expectProblem(406, "Not acceptable")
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

      // The example schemes are open to every sector, so the captured responses cannot show a scheme
      // being left out for its sector.
      @Test
      fun `a sector filter leaves out schemes for other sectors, and keeps those open to every sector`() {
        jdbcClient.sql(
          """
          insert into scheme_sectors (scheme_id, sector) values
            ('example-growth-loan', 'manufacturing'),
            ('example-growth-equity', 'construction'),
            ('example-hiring-grant', 'agriculture')
          """,
        ).update()

        assertThat(ids("sector=manufacturing"))
          .hasSize(9)
          .contains("example-growth-loan", "example-innovation-loan")
          .doesNotContain("example-growth-equity", "example-hiring-grant")
        assertThat(ids("sector=manufacturing&sector=construction"))
          .hasSize(10)
          .contains("example-growth-loan", "example-growth-equity")
          .doesNotContain("example-hiring-grant")
        assertThat(ids("sector=no-such-sector"))
          .hasSize(8)
          .doesNotContain("example-growth-loan", "example-growth-equity", "example-hiring-grant")
      }

      @Test
      fun `a repeated purpose filter matches schemes for any of the purposes`() {
        val premises = ids("purpose=premises")
        val equipment = ids("purpose=equipment")

        assertThat(premises).isNotEqualTo(equipment)
        assertThat(ids("purpose=premises&purpose=equipment"))
          .containsExactlyInAnyOrderElementsOf((premises + equipment).distinct())
      }

      @Test
      fun `a list with no schemes is empty, not an error`() {
        jdbcClient.sql("delete from schemes").update()

        get("/v1/schemes")
          .expectStatus().isOk
          .expectBody().json("""{"example": false, "count": 0, "schemes": []}""", JsonCompareMode.STRICT)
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

      @Test
      fun `a path that does not exist is not shown to a caller without a token`() {
        webTestClient.get().uri("/v1/nothing-here").exchange().expectProblem(401, "Token required")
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

      // The example schemes leave these properties empty, so the captured responses do not cover them.
      @Test
      fun `the properties the example schemes leave empty are published when a scheme has them`() {
        jdbcClient.sql(
          """
          update schemes set
            who_can_apply = 'Limited companies that have traded for two years',
            application_url = 'https://www.example.com/growth-loan/apply',
            status = 'closed-cyclical',
            status_checked_on = '2026-10-01',
            replaced_by = 'example-innovation-loan',
            next_round = 'Opens again in the spring',
            review_by = '2027-03-01',
            match_funding_required = true,
            match_funding_percent = 40,
            closes_on = '2026-12-31',
            support_speed = '1-to-3-months',
            premises_required = false,
            premises_tenure = 'rent'
          where id = 'example-growth-loan'
          """,
        ).update()
        val lists = listOf(
          "scheme_sectors" to listOf("manufacturing", "construction"),
          "scheme_business_stages" to listOf("trading", "established"),
          "scheme_legal_structures" to listOf("limited-company"),
          "scheme_spend_types" to listOf("revenue", "capital"),
        )
        for ((table, values) in lists) {
          for (value in values) {
            jdbcClient.sql("insert into $table values ('example-growth-loan', :value)").param("value", value).update()
          }
        }

        get("/v1/schemes/example-growth-loan").expectStatus().isOk.expectBody().json(
          """
          {
            "id": "example-growth-loan",
            "whoCanApply": "Limited companies that have traded for two years",
            "applicationUrl": "https://www.example.com/growth-loan/apply",
            "status": "closed-cyclical",
            "statusCheckedOn": "2026-10-01",
            "replacedBy": "example-innovation-loan",
            "nextRound": "Opens again in the spring",
            "reviewBy": "2027-03-01",
            "sectors": ["construction", "manufacturing"],
            "businessStages": ["established", "trading"],
            "legalStructures": ["limited-company"],
            "spendTypes": ["capital", "revenue"],
            "closesOn": "2026-12-31",
            "supportSpeed": "1-to-3-months",
            "matchFundingRequired": true,
            "matchFundingPercent": 40,
            "premisesRequired": false,
            "premisesTenure": "rent"
          }
          """,
          JsonCompareMode.LENIENT,
        )
      }

      @Test
      fun `the yes or no properties of a grant and of an equity scheme are published, whether yes or no`() {
        jdbcClient.sql(
          "update grant_details set paid_in_arrears = true, subsidy_control_applies = false " +
            "where scheme_id = 'example-hiring-grant'",
        ).update()
        jdbcClient.sql(
          "update equity_details set ownership_exchange_required = true, follow_on_investment_available = false " +
            "where scheme_id = 'example-growth-equity'",
        ).update()

        get("/v1/schemes/example-hiring-grant").expectStatus().isOk.expectBody()
          .jsonPath("paidInArrears").isEqualTo(true)
          .jsonPath("subsidyControlApplies").isEqualTo(false)
        get("/v1/schemes/example-growth-equity").expectStatus().isOk.expectBody()
          .jsonPath("ownershipExchangeRequired").isEqualTo(true)
          .jsonPath("followOnInvestmentAvailable").isEqualTo(false)
      }

      @Test
      fun `a scheme for a county is published as the districts in it, each once`() {
        jdbcClient.sql("delete from scheme_areas where scheme_id = 'example-growth-loan'").update()
        // Cambridgeshire, and Cambridge, which is one of its five districts.
        jdbcClient.sql(
          "insert into scheme_areas (scheme_id, area_code) values " +
            "('example-growth-loan', 'E10000003'), ('example-growth-loan', 'E07000008')",
        ).update()

        get("/v1/schemes/example-growth-loan").expectStatus().isOk.expectBody()
          .jsonPath("areas").value<Map<String, Any>> {
            assertThat(it).isEqualTo(
              mapOf("localAuthorities" to listOf("E07000008", "E07000009", "E07000010", "E07000011", "E07000012")),
            )
          }
      }

      @Test
      fun `a scheme with no eligibility criteria has an empty list, not a missing one`() {
        jdbcClient.sql("delete from scheme_eligibility where scheme_id = 'example-growth-loan'").update()

        get("/v1/schemes/example-growth-loan").expectStatus().isOk.expectBody()
          .jsonPath("eligibility").isArray
          .jsonPath("eligibility").isEmpty
      }
    }
  }
}
