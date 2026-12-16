package uk.gov.business.fundingdata.resource;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.integration.IntegrationTestBase;

@DisplayName("GET /v1/scheme-origins")
class OriginResourceTest extends IntegrationTestBase {

    private static final String PAGE = "https://www.example.com/fund?a=1&b=two words";

    @Autowired
    private JsonMapper jsonMapper;

    // The example schemes come from the workbook, as every scheme held before origins does.
    @BeforeEach
    void addOneOfEachOtherKind() {
        jdbcClient.sql("""
                        insert into schemes (id, type, name, provider, summary, url, checked_on, checked_by, source_type,
                          origin_kind, origin_reference)
                        values
                          ('from-page', 'grant', 'From a page', 'Example', 'Example', 'https://www.example.com',
                            '2026-12-01', 'Example checker', 'flagship-national', 'validator', :page),
                          ('typed-in', 'grant', 'Typed in', 'Example', 'Example', 'https://www.example.com',
                            '2026-12-01', null, null, 'entered-by-hand', null)""").param("page", PAGE).update();
    }

    @Nested
    @DisplayName("is secured")
    class Security {

        @Test
        void byToken() {
            assertSecured("/v1/scheme-origins");
        }

        @Test
        void byTheWriteRole() {
            expectProblem(get("/v1/scheme-origins"), 403, "Not allowed");
        }

        @Test
        void andCannotBeChanged() {
            for (var method : List.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE)) {
                var response = webTestClient
                        .method(method)
                        .uri("/v1/scheme-origins")
                        .headers(setAuthorisation(Roles.WRITE))
                        .exchange();
                expectProblem(response, 405, "Method not allowed");
            }
        }
    }

    @Nested
    @DisplayName("is checked")
    class Validation {

        @Test
        void filterThatIsNotRecognisedIsRefused() {
            expectProblem(getOrigins("?type=loan"), 400, "Unknown filter")
                    .jsonPath("detail")
                    .isEqualTo("Filter by id, kind, reference. Not recognised: type");
        }

        // Ignoring any of these would give back schemes that were not asked for.
        @ParameterizedTest
        @CsvSource({
            "?kind=magic, 'kind must be one of workbook, validator, entered-by-hand'",
            "?kind=Workbook, 'kind must be one of workbook, validator, entered-by-hand'",
            "?id=, id must have a value",
            "?reference=%20, reference must have a value",
            "?reference=a%00b, reference must have a value",
            "?id=typed-in&id=from-page, id can be given only once"
        })
        void filterThatCannotBeUsedIsRefused(String query, String detail) {
            expectProblem(getOrigins(query), 400, "Invalid filter")
                    .jsonPath("detail")
                    .isEqualTo(detail);
        }
    }

    @Nested
    @DisplayName("works")
    class HappyPath {

        @Test
        void everySchemeIsListedInOrderWithWhatIsHeldAndNotPublished() {
            var origins = origins("");

            var ids = jdbcClient
                    .sql("select id from schemes order by id")
                    .query(String.class)
                    .list();
            assertThat(ids(origins)).isEqualTo(ids);
            assertThat(origins.get("count").asInt()).isEqualTo(ids.size());
            assertThat(one("from-page")).isEqualTo(jsonMapper.readTree("""
                    {"id": "from-page", "name": "From a page", "status": "open", "version": 0,
                     "origin": {"kind": "validator", "reference": "https://www.example.com/fund?a=1&b=two words"},
                     "sourceType": "flagship-national", "checkedBy": "Example checker"}"""));
            // What has no value is left out
            assertThat(one("typed-in")).isEqualTo(jsonMapper.readTree("""
                    {"id": "typed-in", "name": "Typed in", "status": "open", "version": 0,
                     "origin": {"kind": "entered-by-hand"}}"""));
        }

        // In a database of its own, taken to the version before, as Heroku's is when this is deployed.
        @Test
        void schemesHeldBeforeOriginsAreGivenTheWorkbookByTheMigration(
                @Value("${spring.datasource.url}") String url,
                @Value("${spring.datasource.username}") String username,
                @Value("${spring.datasource.password}") String password) {
            var ownUrl = url.replaceFirst("/funding_test\\b", "/before_origins");
            assertThat(ownUrl).isNotEqualTo(url);
            var database = new DriverManagerDataSource(ownUrl, username, password);
            var client = JdbcClient.create(database);
            var flyway = Flyway.configure().dataSource(database).locations("classpath:db/migration");
            jdbcClient.sql("create database before_origins").update();
            try {
                flyway.target("6").load().migrate();
                new ResourceDatabasePopulator(new ClassPathResource("db/example-schemes.sql")).execute(database);
                client.sql("select record_loaded_schemes()").query().singleRow();
                var held =
                        client.sql("select * from schemes order by id").query().listOfRows();
                var history = client.sql("select * from scheme_changes order by id");
                var recorded = history.query().listOfRows().toString();
                assertThat(held).isNotEmpty();

                flyway.target("7").load().migrate();

                var workbook =
                        Map.<String, Object>of("origin_kind", "workbook", "origin_reference", "one-platform-workbook");
                assertThat(client.sql("select * from schemes order by id")
                                .query()
                                .listOfRows())
                        .hasSameSizeAs(held)
                        .allSatisfy(scheme -> assertThat(scheme).containsAllEntriesOf(workbook))
                        .extracting(scheme -> scheme.get("id"))
                        .containsExactlyElementsOf(
                                held.stream().map(scheme -> scheme.get("id")).toList());
                assertThat(history.query().listOfRows()).hasToString(recorded);
            } finally {
                jdbcClient.sql("drop database before_origins with (force)").update();
            }
        }

        @Test
        void schemesLoadedWithNoOriginCameFromTheWorkbook() {
            assertThat(one("example-growth-loan").get("origin"))
                    .isEqualTo(
                            jsonMapper.readTree("{\"kind\": \"workbook\", \"reference\": \"one-platform-workbook\"}"));
        }

        @Test
        void filtersMustAllMatch() {
            assertThat(ids(origins("?kind=validator"))).containsExactly("from-page");
            assertThat(ids(origins("?kind=entered-by-hand"))).containsExactly("typed-in");
            assertThat(ids(origins("?kind=workbook&reference=one-platform-workbook")))
                    .hasSizeGreaterThan(5)
                    .doesNotContain("from-page", "typed-in")
                    .isEqualTo(ids(origins("?reference=one-platform-workbook")));
            assertThat(ids(origins("?reference=https://www.example.com/fund?a=1%26b=two%20words")))
                    .containsExactly("from-page");
            assertThat(ids(origins("?kind=workbook&id=typed-in"))).isEmpty();
            // The whole reference must match, letter for letter
            assertThat(ids(origins("?reference=One-Platform-Workbook"))).isEmpty();
            assertThat(ids(origins("?id=no-such-scheme"))).isEmpty();
        }

        @Test
        void versionIsTheNewestInTheHistory() {
            record();
            assertThat(one("typed-in").get("version").asInt()).isEqualTo(1);

            jdbcClient
                    .sql("update schemes set name = 'Another name' where id = 'typed-in'")
                    .update();
            record();

            assertThat(one("typed-in").get("version").asInt()).isEqualTo(2);
            assertThat(one("from-page").get("version").asInt()).isEqualTo(1);
        }

        @Test
        void responseIsNotKept() {
            getOrigins("").expectStatus().isOk().expectHeader().valueEquals("Cache-Control", "no-store");
        }

        private void record() {
            jdbcClient.sql("select record_loaded_schemes()").query().singleRow();
        }
    }

    private WebTestClient.ResponseSpec getOrigins(String query) {
        // The address is already encoded, so it is not encoded again
        return webTestClient
                .get()
                .uri(address -> URI.create(address.path("/v1/scheme-origins").build() + query))
                .headers(setAuthorisation(Roles.WRITE))
                .exchange();
    }

    private JsonNode origins(String query) {
        return jsonMapper.readTree(getOrigins(query)
                .expectStatus()
                .isOk()
                .expectBody()
                .returnResult()
                .getResponseBody());
    }

    private JsonNode one(String id) {
        var origins = origins("?id=" + id);
        assertThat(origins.get("count").asInt()).isEqualTo(1);
        return origins.get("schemes").get(0);
    }

    private static List<String> ids(JsonNode origins) {
        return origins.get("schemes")
                .valueStream()
                .map(scheme -> scheme.get("id").asString())
                .toList();
    }
}
