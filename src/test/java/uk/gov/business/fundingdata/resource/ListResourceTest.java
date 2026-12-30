package uk.gov.business.fundingdata.resource;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.dto.ListValue;
import uk.gov.business.fundingdata.integration.IntegrationTestBase;
import uk.gov.business.fundingdata.jpa.repository.ListTable;

@DisplayName("List resource")
class ListResourceTest extends IntegrationTestBase {

    // The property each table is published as.
    private static final Map<String, ListTable> PROPERTIES = Map.of(
            "fundingTypes", ListTable.FUNDING_TYPES,
            "statuses", ListTable.SCHEME_STATUSES,
            "sourceTypes", ListTable.SOURCE_TYPES,
            "sectors", ListTable.SECTORS,
            "purposes", ListTable.PURPOSES,
            "businessStages", ListTable.BUSINESS_STAGES,
            "legalStructures", ListTable.LEGAL_STRUCTURES,
            "spendTypes", ListTable.SPEND_TYPES,
            "supportSpeeds", ListTable.SUPPORT_SPEEDS);

    private static final List<String> LEVELS = List.of("country", "region", "county", "local-authority");

    @Autowired
    private JsonMapper jsonMapper;

    @Nested
    @DisplayName("GET /v1/lists")
    class GetLists {

        @Nested
        @DisplayName("is secured")
        class Security {

            @Test
            void byTokenAndRole() {
                assertSecured("/v1/lists");
            }
        }

        @Nested
        @DisplayName("validates requests")
        class Validation {

            // A caller who asks for one list must not be left thinking that is what they were sent.
            @Test
            void filterIsAnErrorBecauseThisTakesNone() {
                expectProblem(get("/v1/lists?list=sectors"), 400, "Unknown filter")
                        .jsonPath("detail")
                        .isEqualTo("This takes no filters. Not recognised: list");
            }

            @Test
            void responseFormatTheApiDoesNotHaveIsRefused() {
                var response = webTestClient
                        .get()
                        .uri("/v1/lists")
                        .headers(setAuthorisation())
                        .accept(MediaType.TEXT_HTML)
                        .exchange();

                expectProblem(response, 406, "Not acceptable");
            }

            @Test
            void onlyReadingIsAllowedWhateverTheRole() {
                var response = webTestClient
                        .post()
                        .uri("/v1/lists")
                        .headers(setAuthorisation(Roles.WRITE))
                        .bodyValue("{}")
                        .exchange();

                expectProblem(response.expectHeader().valueEquals("Allow", "GET"), 405, "Method not allowed");
            }
        }

        @Nested
        @DisplayName("works")
        class HappyPath {

            @Test
            void everyListIsPublishedAsItsTableHoldsItInOrderOfName() {
                var lists = lists();

                PROPERTIES.forEach((property, table) -> {
                    var inTable = jdbcClient
                            .sql("select code, name from " + table.getTableName() + " order by name, code")
                            .query((rs, _) -> new ListValue(rs.getString("code"), rs.getString("name")))
                            .list();
                    var published = lists.get(property)
                            .valueStream()
                            .map(value -> new ListValue(
                                    value.get("code").asString(),
                                    value.get("name").asString()))
                            .toList();

                    assertThat(published).describedAs(property).isNotEmpty().isEqualTo(inTable);
                });
                // A table added to ListTable has to be published, and checked here.
                assertThat(PROPERTIES.values()).containsExactlyInAnyOrder(ListTable.values());
                // Nothing else is published.
                var expectedProperties = new ArrayList<>(PROPERTIES.keySet());
                expectedProperties.add("areas");
                expectedProperties.add("areaGroups");
                assertThat(lists.propertyNames()).containsExactlyInAnyOrderElementsOf(expectedProperties);
            }

            @Test
            void listIsPublishedWithTheCodeAndNameOfEachValue() {
                get("/v1/lists")
                        .expectStatus()
                        .isOk()
                        .expectHeader()
                        .contentType(MediaType.APPLICATION_JSON)
                        .expectBody()
                        .jsonPath("fundingTypes")
                        .isEqualTo(List.of(
                                value("equity", "Equity investment"), value("grant", "Grant"), value("loan", "Loan")));
            }

            @Test
            void areasAreCountriesThenRegionsCountiesAndLocalAuthoritiesEachInOrderOfName() {
                var areas = lists().get("areas");
                var levels = areas.valueStream()
                        .map(area -> LEVELS.indexOf(area.get("level").asString()))
                        .toList();
                var inTable = jdbcClient
                        .sql("select count(*) from areas")
                        .query(Integer.class)
                        .single();

                assertThat(areas.size()).isEqualTo(inTable);
                assertThat(levels).doesNotContain(-1).isSorted().containsAll(List.of(0, 1, 2, 3));
                assertThat(areas.valueStream()
                                .limit(4)
                                .map(area -> area.get("name").asString()))
                        .containsExactly("England", "Northern Ireland", "Scotland", "Wales");
                assertThat(area(areas, "E92000001")).isEqualTo(jsonMapper.readTree("""
                        {"code": "E92000001", "name": "England", "level": "country"}"""));
            }

            @Test
            void countyHasTheDistrictsInItAndNoOtherAreaHasAny() {
                var areas = lists().get("areas");
                var cambridgeshire = area(areas, "E10000003");

                assertThat(cambridgeshire.get("name").asString()).isEqualTo("Cambridgeshire");
                assertThat(cambridgeshire.get("level").asString()).isEqualTo("county");
                assertThat(strings(cambridgeshire.get("districts")))
                        .containsExactly("E07000008", "E07000009", "E07000010", "E07000011", "E07000012");

                for (JsonNode area : areas) {
                    boolean isCounty = area.get("level").asString().equals("county");
                    assertThat(area.has("districts"))
                            .describedAs(area.get("name").asString())
                            .isEqualTo(isCounty);
                    if (isCounty) {
                        // Each district is on the list itself, as a local authority.
                        assertThat(strings(area.get("districts")))
                                .isNotEmpty()
                                .allSatisfy(district -> assertThat(area(areas, district)
                                                .get("level")
                                                .asString())
                                        .isEqualTo("local-authority"));
                    }
                }
            }

            @Test
            void groupHasTheLocalAuthoritiesInItAndEachIsOnTheListOfAreas() {
                var lists = lists();
                var areas = lists.get("areas");
                var groups = lists.get("areaGroups");

                assertThat(area(groups, "E47000002")).isEqualTo(jsonMapper.readTree("""
                        {"code": "E47000002", "name": "South Yorkshire", "kind": "combined-authority",
                         "localAuthorities": ["E08000017", "E08000018", "E08000038", "E08000039"]}"""));
                assertThat(area(groups, "E11000007")).isEqualTo(jsonMapper.readTree("""
                        {"code": "E11000007", "name": "Tyne and Wear", "kind": "metropolitan-county",
                         "localAuthorities": ["E08000021", "E08000022", "E08000023", "E08000024", "E08000037"]}"""));
                assertThat(groups.valueStream().map(group -> group.get("kind").asString()))
                        .hasSize(25)
                        .containsOnly("combined-authority", "metropolitan-county");
                assertThat(groups.valueStream().map(group -> group.get("name").asString()))
                        .isSortedAccordingTo(String.CASE_INSENSITIVE_ORDER)
                        .startsWith("Cambridgeshire and Peterborough", "Cheshire and Warrington", "Cumbria")
                        .endsWith("West Yorkshire", "West Yorkshire", "York and North Yorkshire");
                for (JsonNode group : groups) {
                    assertThat(strings(group.get("localAuthorities")))
                            .describedAs(group.get("name").asString())
                            .hasSizeGreaterThan(1)
                            .isSorted()
                            .allSatisfy(member -> assertThat(
                                            area(areas, member).get("level").asString())
                                    .isEqualTo("local-authority"));
                }
            }

            // A group in the list of areas would look like a value that a scheme can have.
            @Test
            void groupIsNotAnArea() {
                var lists = lists();
                var codes = lists.get("areas")
                        .valueStream()
                        .map(area -> area.get("code").asString())
                        .toList();

                assertThat(lists.get("areaGroups")
                                .valueStream()
                                .map(group -> group.get("code").asString()))
                        .isNotEmpty()
                        .doesNotContainAnyElementsOf(codes);
            }

            @Test
            void valueAddedToTableIsPublishedWithNoChangeToTheCode() {
                jdbcClient
                        .sql("insert into sectors (code, name) values ('aardvark-keeping', 'Aardvark keeping')")
                        .update();
                try {
                    get("/v1/lists")
                            .expectStatus()
                            .isOk()
                            .expectBody()
                            .jsonPath("sectors[0]")
                            .isEqualTo(value("aardvark-keeping", "Aardvark keeping"));
                } finally {
                    // The lists are not reset between tests, as the schemes are.
                    jdbcClient
                            .sql("delete from sectors where code = 'aardvark-keeping'")
                            .update();
                }
            }

            // The lists change only when a migration adds a value, so they can be kept for longer than a
            // scheme, but only by the client that asked.
            @Test
            void clientThatAskedCanKeepTheListsForAnHour() {
                get("/v1/lists")
                        .expectStatus()
                        .isOk()
                        .expectHeader()
                        .valueEquals("Cache-Control", "private, max-age=3600");
            }

            @Test
            void listsArePublishedWhenThereAreNoSchemes() {
                jdbcClient.sql("delete from schemes").update();

                get("/v1/lists")
                        .expectStatus()
                        .isOk()
                        .expectBody()
                        .jsonPath("supportSpeeds")
                        .isEqualTo(List.of(
                                value("1-to-3-months", "In 1 to 3 months"),
                                value("4-to-6-months", "In 4 to 6 months"),
                                value("less-than-1-month", "In less than 1 month"),
                                value("over-6-months", "More than 6 months")));
            }
        }
    }

    private JsonNode lists() {
        var body = get("/v1/lists")
                .expectStatus()
                .isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        return jsonMapper.readTree(body);
    }

    private static JsonNode area(JsonNode areas, String code) {
        return areas.valueStream()
                .filter(area -> area.get("code").asString().equals(code))
                .findFirst()
                .orElseThrow(() -> new AssertionError("There is no area " + code));
    }

    private static List<String> strings(JsonNode array) {
        return array.valueStream().map(JsonNode::asString).toList();
    }

    // A value as the JSON holds it, to compare with what a response gives.
    private static Map<String, String> value(String code, String name) {
        return Map.of("code", code, "name", name);
    }
}
