package uk.gov.business.fundingdata.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.secondKey;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.token;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.unknownKey;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.business.fundingdata.integration.IntegrationTestBase;

/**
 * The files in {@code src/test/resources/expected} are the TypeScript API's responses for the same example
 * schemes, so these tests check this API publishes exactly what that one does.
 */
@DisplayName("Scheme resource")
class SchemeResourceTest extends IntegrationTestBase {

    @Autowired
    private JsonMapper jsonMapper;

    @Nested
    @DisplayName("GET /v1/schemes")
    class GetSchemes {

        @Nested
        @DisplayName("is secured")
        class Security {

            @Test
            void byTokenAndRole() {
                assertSecured("/v1/schemes");
                assertSecured("/v1/schemes?type=loan");
            }

            // A request that would change data is asked for a token like any other. It is not refused for a
            // different reason first.
            @Test
            void requestThatIsNotGetNeedsTokenLikeAnyOther() {
                expectProblem(webTestClient.post().uri("/v1/schemes").exchange(), 401, "Token required");
                expectProblem(
                        webTestClient
                                .delete()
                                .uri("/v1/schemes/example-growth-loan")
                                .exchange(),
                        401,
                        "Token required");
                expectProblem(
                        webTestClient
                                .post()
                                .uri("/v1/schemes")
                                .header("Authorization", "Bearer not-a-token")
                                .exchange(),
                        401,
                        "Token not recognised");
            }

            // The API has two public keys in these tests, as it has one for the workflow and one for each
            // developer. A token signed with either is accepted.
            @Test
            void tokenSignedWithAnyOfTheApisKeysIsAccepted() {
                getWithToken("/v1/schemes", token().sign()).expectStatus().isOk();
                getWithToken("/v1/schemes", token().signedWith(secondKey()).sign())
                        .expectStatus()
                        .isOk();
            }

            @Test
            void roleCanBeGivenWithOrWithoutTheRolePrefix() {
                webTestClient
                        .get()
                        .uri("/v1/schemes")
                        .headers(setAuthorisation("ROLE_FUNDING_DATA__RO"))
                        .exchange()
                        .expectStatus()
                        .isOk();
            }
        }

        @Nested
        @DisplayName("validates requests")
        class Validation {

            @Test
            void filterThatIsNotRecognisedIsAnErrorNotIgnored() {
                expectProblem(get("/v1/schemes?secter=manufacturing"), 400, "Unknown filter")
                        .json(resource("/expected/problem-unknown-filter.json"), JsonCompareMode.STRICT);
            }

            @Test
            void typeThatIsNotOnTheListIsAnError() {
                expectProblem(get("/v1/schemes?type=mortgage"), 400, "Invalid type")
                        .json(resource("/expected/problem-invalid-type.json"), JsonCompareMode.STRICT);
            }

            @Test
            void valueIsNotSplitAtCommas() {
                expectProblem(get("/v1/schemes?type=loan,grant"), 400, "Invalid type")
                        .jsonPath("detail")
                        .isEqualTo("type must be one of loan, grant, equity. Not recognised: loan,grant");
            }

            @Test
            void responseFormatTheApiDoesNotHaveIsRefused() {
                var response = webTestClient
                        .get()
                        .uri("/v1/schemes")
                        .headers(setAuthorisation())
                        .accept(MediaType.TEXT_HTML)
                        .exchange();

                expectProblem(response, 406, "Not acceptable");
            }

            @Test
            void onlyReadingIsAllowed() {
                var response = webTestClient
                        .post()
                        .uri("/v1/schemes")
                        .headers(setAuthorisation())
                        .bodyValue("{}")
                        .exchange();

                expectProblem(response.expectHeader().valueEquals("Allow", "GET"), 405, "Method not allowed");
            }
        }

        @Nested
        @DisplayName("works")
        class HappyPath {

            @Test
            void everySchemeIsListedExactlyAsTheTypeScriptApiListsThem() {
                get("/v1/schemes")
                        .expectStatus()
                        .isOk()
                        .expectHeader()
                        .contentType(MediaType.APPLICATION_JSON)
                        .expectBody()
                        .json(resource("/expected/schemes.json"), JsonCompareMode.STRICT);
            }

            @Test
            void schemesAreFilteredByTypeSectorAndPurposeAsTheTypeScriptApiFiltersThem() {
                var expected = Map.of(
                        "type=grant", "schemes-type-grant.json",
                        "type=loan&type=equity", "schemes-type-loan-equity.json",
                        "purpose=premises", "schemes-purpose-premises.json",
                        "sector=manufacturing&purpose=equipment",
                                "schemes-sector-manufacturing-purpose-equipment.json");

                expected.forEach((query, file) -> get("/v1/schemes?" + query)
                        .expectStatus()
                        .isOk()
                        .expectBody()
                        .json(resource("/expected/" + file), JsonCompareMode.STRICT));
            }

            @Test
            void filterWithNoValueIsIgnored() {
                get("/v1/schemes?type=&sector=")
                        .expectStatus()
                        .isOk()
                        .expectBody()
                        .json(resource("/expected/schemes.json"), JsonCompareMode.STRICT);
            }

            @Test
            void listSaysWhenNoSchemeInItIsMadeUp() {
                jdbcClient.sql("update schemes set example = false").update();

                get("/v1/schemes").expectBody().jsonPath("example").isEqualTo(false);
            }

            // The example schemes are open to every sector, so the captured responses cannot show a scheme
            // being left out for its sector.
            @Test
            void sectorFilterLeavesOutSchemesForOtherSectorsAndKeepsThoseOpenToEverySector() {
                jdbcClient.sql("""
                                insert into scheme_sectors (scheme_id, sector) values
                                  ('example-growth-loan', 'manufacturing'),
                                  ('example-growth-equity', 'construction'),
                                  ('example-hiring-grant', 'agriculture')
                                """).update();

                assertThat(ids("sector=manufacturing"))
                        .hasSize(9)
                        .contains("example-growth-loan", "example-innovation-loan")
                        .doesNotContain("example-growth-equity", "example-hiring-grant");
                assertThat(ids("sector=manufacturing&sector=construction"))
                        .hasSize(10)
                        .contains("example-growth-loan", "example-growth-equity")
                        .doesNotContain("example-hiring-grant");
                assertThat(ids("sector=no-such-sector"))
                        .hasSize(8)
                        .doesNotContain("example-growth-loan", "example-growth-equity", "example-hiring-grant");
            }

            @Test
            void repeatedPurposeFilterMatchesSchemesForAnyOfThePurposes() {
                List<String> premises = ids("purpose=premises");
                List<String> equipment = ids("purpose=equipment");
                List<String> either = Stream.concat(premises.stream(), equipment.stream())
                        .distinct()
                        .toList();

                assertThat(premises).isNotEqualTo(equipment);
                assertThat(ids("purpose=premises&purpose=equipment")).containsExactlyInAnyOrderElementsOf(either);
            }

            @Test
            void listWithNoSchemesIsEmptyNotAnError() {
                jdbcClient.sql("delete from schemes").update();

                get("/v1/schemes").expectStatus().isOk().expectBody().json("""
                                {"example": false, "count": 0, "schemes": []}
                                """, JsonCompareMode.STRICT);
            }
        }
    }

    @Nested
    @DisplayName("GET /v1/schemes/{id}")
    class GetScheme {

        @Nested
        @DisplayName("is secured")
        class Security {

            @Test
            void byTokenAndRole() {
                assertSecured("/v1/schemes/example-growth-loan");
                // Whether a scheme exists is not shown to a caller without a token.
                assertSecured("/v1/schemes/no-such-scheme");
            }
        }

        @Nested
        @DisplayName("validates requests")
        class Validation {

            @Test
            void schemeThatDoesNotExistIsReportedAsTheTypeScriptApiReportsIt() {
                expectProblem(get("/v1/schemes/no-such-scheme"), 404, "Scheme not found")
                        .json(resource("/expected/problem-scheme-not-found.json"), JsonCompareMode.STRICT);
            }

            @Test
            void pathThatDoesNotExistIsReported() {
                expectProblem(get("/v1/nothing-here"), 404, "Not found");
            }

            @Test
            void pathThatDoesNotExistIsNotShownToCallerWithoutToken() {
                expectProblem(webTestClient.get().uri("/v1/nothing-here").exchange(), 401, "Token required");
            }
        }

        @Nested
        @DisplayName("works")
        class HappyPath {

            @Test
            void everySchemeCanBeReadByItsIdentifierExactlyAsTheTypeScriptApiPublishesIt() {
                var schemes =
                        jsonMapper.readTree(resource("/expected/schemes.json")).get("schemes");

                for (JsonNode scheme : schemes) {
                    get("/v1/schemes/" + scheme.get("id").asString())
                            .expectStatus()
                            .isOk()
                            .expectHeader()
                            .valueEquals("Cache-Control", "private, max-age=300")
                            .expectBody()
                            .json(scheme.toString(), JsonCompareMode.STRICT);
                }
            }

            // The example schemes leave these properties empty, so the captured responses do not cover them.
            @Test
            void propertiesTheExampleSchemesLeaveEmptyArePublishedWhenSchemeHasThem() {
                jdbcClient.sql("""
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
                                """).update();
                var lists = Map.of(
                        "scheme_sectors", List.of("manufacturing", "construction"),
                        "scheme_business_stages", List.of("trading", "established"),
                        "scheme_legal_structures", List.of("limited-company"),
                        "scheme_spend_types", List.of("revenue", "capital"));
                lists.forEach((table, values) -> values.forEach(value -> jdbcClient
                        .sql("insert into " + table + " values ('example-growth-loan', :value)")
                        .param("value", value)
                        .update()));

                get("/v1/schemes/example-growth-loan")
                        .expectStatus()
                        .isOk()
                        .expectBody()
                        .json("""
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
                                """, JsonCompareMode.LENIENT);
            }

            @Test
            void yesOrNoPropertiesOfGrantAndOfEquitySchemeArePublishedWhetherYesOrNo() {
                jdbcClient.sql("""
                                update grant_details set paid_in_arrears = true, subsidy_control_applies = false
                                where scheme_id = 'example-hiring-grant'
                                """).update();
                jdbcClient.sql("""
                                update equity_details
                                set ownership_exchange_required = true, follow_on_investment_available = false
                                where scheme_id = 'example-growth-equity'
                                """).update();

                get("/v1/schemes/example-hiring-grant")
                        .expectStatus()
                        .isOk()
                        .expectBody()
                        .jsonPath("paidInArrears")
                        .isEqualTo(true)
                        .jsonPath("subsidyControlApplies")
                        .isEqualTo(false);
                get("/v1/schemes/example-growth-equity")
                        .expectStatus()
                        .isOk()
                        .expectBody()
                        .jsonPath("ownershipExchangeRequired")
                        .isEqualTo(true)
                        .jsonPath("followOnInvestmentAvailable")
                        .isEqualTo(false);
            }

            @Test
            void schemeForCountyIsPublishedAsTheDistrictsInItEachOnce() {
                jdbcClient
                        .sql("delete from scheme_areas where scheme_id = 'example-growth-loan'")
                        .update();
                // Cambridgeshire, and Cambridge, which is one of its five districts.
                jdbcClient.sql("""
                                insert into scheme_areas (scheme_id, area_code) values
                                  ('example-growth-loan', 'E10000003'),
                                  ('example-growth-loan', 'E07000008')
                                """).update();

                get("/v1/schemes/example-growth-loan")
                        .expectStatus()
                        .isOk()
                        .expectBody()
                        .jsonPath("areas.localAuthorities")
                        .isEqualTo(List.of("E07000008", "E07000009", "E07000010", "E07000011", "E07000012"))
                        .jsonPath("areas.countries")
                        .doesNotExist()
                        .jsonPath("areas.regions")
                        .doesNotExist();
            }

            @Test
            void schemeWithNoEligibilityCriteriaHasAnEmptyListNotMissingOne() {
                jdbcClient
                        .sql("delete from scheme_eligibility where scheme_id = 'example-growth-loan'")
                        .update();

                get("/v1/schemes/example-growth-loan")
                        .expectStatus()
                        .isOk()
                        .expectBody()
                        .jsonPath("eligibility")
                        .isArray()
                        .jsonPath("eligibility")
                        .isEmpty();
            }
        }
    }

    private WebTestClient.ResponseSpec get(String uri) {
        return webTestClient.get().uri(uri).headers(setAuthorisation()).exchange();
    }

    private WebTestClient.ResponseSpec getWithToken(String uri, String token) {
        return webTestClient
                .get()
                .uri(uri)
                .headers(headers -> headers.setBearerAuth(token))
                .exchange();
    }

    // The identifiers of the schemes a list request returns.
    private List<String> ids(String query) {
        var body = get("/v1/schemes?" + query)
                .expectStatus()
                .isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        return jsonMapper
                .readTree(body)
                .get("schemes")
                .valueStream()
                .map(scheme -> scheme.get("id").asString())
                .toList();
    }

    private static WebTestClient.BodyContentSpec expectProblem(
            WebTestClient.ResponseSpec response, int status, String title) {
        return response.expectStatus()
                .isEqualTo(status)
                .expectHeader()
                .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("type")
                .isEqualTo("about:blank")
                .jsonPath("title")
                .isEqualTo(title)
                .jsonPath("status")
                .isEqualTo(status);
    }

    // The checks every protected endpoint must pass.
    private void assertSecured(String uri) {
        var noToken = webTestClient
                .get()
                .uri(uri)
                .exchange()
                .expectHeader()
                .valueEquals("WWW-Authenticate", "Bearer")
                .expectHeader()
                .valueEquals("Cache-Control", "no-store");
        expectProblem(noToken, 401, "Token required")
                .jsonPath("detail")
                .isEqualTo("Send your token in the Authorization header, as the word Bearer followed by the token");

        // A valid token without the role: one with other roles, with an empty list, or with no list at all
        var withoutTheRole = List.of(
                token().roles("BANANAS").sign(),
                token().roles().sign(),
                token().withoutRolesClaim().sign());
        for (var token : withoutTheRole) {
            var response = getWithToken(uri, token).expectHeader().valueEquals("Cache-Control", "no-store");
            expectProblem(response, 403, "Not allowed")
                    .jsonPath("detail")
                    .isEqualTo("The token does not have the role this needs");
        }

        // Tokens that are not valid
        var notValid = List.of(
                token().expiresIn(Duration.ofMinutes(-5)).sign(),
                token().withoutExpiry().sign(),
                token().signedWith(unknownKey()).sign(),
                token().issuer("someone-else").sign(),
                token().audience("another-api").sign(),
                "not-a-token");
        for (var token : notValid) {
            var response = getWithToken(uri, token)
                    .expectHeader()
                    .valueEquals("WWW-Authenticate", "Bearer error=\"invalid_token\"");
            expectProblem(response, 401, "Token not recognised");
        }

        // Not sent as a Bearer token
        var basic = webTestClient
                .get()
                .uri(uri)
                .header("Authorization", "Basic " + token().sign())
                .exchange();
        expectProblem(basic, 401, "Token not recognised");
    }
}
