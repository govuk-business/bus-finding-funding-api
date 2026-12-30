package uk.gov.business.fundingdata.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.token;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Stream;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.dto.Amount;
import uk.gov.business.fundingdata.dto.Areas;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.integration.IntegrationTestBase;

@DisplayName("GET /v1/schemes/{id}/history")
class SchemeHistoryTest extends IntegrationTestBase {

    private static final String PERSON = "sam.jones@dsit.gov.uk";

    private static final String GRANT = """
            {
              "id": "new-grant",
              "type": "grant",
              "name": "New grant",
              "provider": "Example Council",
              "summary": "Grants for new equipment.",
              "url": "https://www.example.com/grant",
              "status": "open",
              "checkedOn": "2026-12-15",
              "areas": {"regions": ["North West"]},
              "amount": {"max": 5000},
              "eligibility": ["Based in the North West"],
              "sourceType": "flagship-national",
              "checkedBy": "Example checker",
              "origin": {"kind": "entered-by-hand"}
            }""";

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Nested
    @DisplayName("is secured")
    class Security {

        @Test
        void byToken() {
            assertSecured("/v1/schemes/new-grant/history");
        }

        @Test
        void byTheWriteRoleBecauseItHoldsEmailAddresses() {
            add();

            var response = get("/v1/schemes/new-grant/history");

            var body =
                    expectProblem(response, 403, "Not allowed").returnResult().getResponseBody();
            assertThat(new String(body, StandardCharsets.UTF_8)).doesNotContain(PERSON);
        }

        @Test
        void andCannotBeChangedOrRemoved() {
            add();

            for (var method : List.of("POST", "PUT", "PATCH", "DELETE")) {
                var response = webTestClient
                        .method(HttpMethod.valueOf(method))
                        .uri("/v1/schemes/new-grant/history")
                        .headers(setAuthorisation(Roles.WRITE))
                        .exchange();
                expectProblem(response, 405, "Method not allowed");
            }
            assertThat(history("new-grant").get("count").asInt()).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("is checked")
    class Validation {

        @Test
        void schemeThatHasNeverExistedIsNotFound() {
            expectProblem(getHistory("no-such-scheme"), 404, "Scheme not found")
                    .jsonPath("detail")
                    .isEqualTo("There is no scheme with the identifier no-such-scheme");
        }
    }

    @Nested
    @DisplayName("works")
    class HappyPath {

        @Test
        void addedSchemeHasOneVersionThatSaysWhoAddedIt() {
            add();

            var history = history("new-grant");

            assertThat(history.propertyNames()).containsExactly("id", "count", "versions");
            assertThat(history.get("id").asString()).isEqualTo("new-grant");
            assertThat(history.get("count").asInt()).isEqualTo(1);
            var version = history.get("versions").get(0);
            assertThat(version.propertyNames())
                    .containsExactly(
                            "version",
                            "change",
                            "changedAt",
                            "service",
                            "tokenId",
                            "person",
                            "sourceType",
                            "checkedBy",
                            "scheme");
            assertThat(version.get("version").asInt()).isEqualTo(1);
            assertThat(version.get("change").asString()).isEqualTo("added");
            assertThat(Duration.between(Instant.parse(version.get("changedAt").asString()), Instant.now()))
                    .isBetween(Duration.ofMinutes(-1), Duration.ofMinutes(1));
            assertThat(version.get("service").asString()).isEqualTo("find-funding");
            assertThat(version.get("tokenId").asString()).isEqualTo("token-1");
            assertThat(version.get("person").asString()).isEqualTo(PERSON);
            assertThat(version.get("sourceType").asString()).isEqualTo("flagship-national");
            assertThat(version.get("checkedBy").asString()).isEqualTo("Example checker");
            assertThat(version.get("scheme").toString()).isEqualTo(published("new-grant"));
        }

        @Test
        void versionsAreNewestFirstAndOnlyOfTheSchemeAskedFor() {
            add();
            recordLoaded();
            jdbcClient
                    .sql("update schemes set name = 'Another name', checked_by = null where id = 'new-grant'")
                    .update();
            recordLoaded();

            var history = history("new-grant");

            assertThat(history.get("count").asInt()).isEqualTo(2);
            var versions = history.get("versions");
            assertThat(versions.valueStream()
                            .map(version -> version.get("version").asInt()))
                    .containsExactly(2, 1);
            assertThat(versions.valueStream()
                            .map(version -> version.at("/scheme/name").asString()))
                    .containsExactly("Another name", "New grant");
            // What has no value is left out
            assertThat(versions.get(0).propertyNames())
                    .containsExactly("version", "change", "changedAt", "sourceType", "scheme");
        }

        @Test
        void versionIsGivenAsItWasRecordedEvenIfTheFormatHasChangedSince() {
            var old = """
                    {"id":"old-scheme","aPropertyOfThePast":"x","another":null,"amount":{"max":1.50}}""";
            jdbcClient
                    .sql(
                            "insert into scheme_changes (scheme_id, change, scheme) values ('old-scheme', 'loaded', cast(:scheme as json))")
                    .param("scheme", old)
                    .update();

            // The scheme is no longer held, and its history still is
            assertThat(getHistory("old-scheme")
                            .expectStatus()
                            .isOk()
                            .expectBody(String.class)
                            .returnResult()
                            .getResponseBody())
                    .contains("\"scheme\":" + old);
        }

        @Test
        void schemePutInTheDatabaseByHandHasNoVersionsUntilOneIsRecorded() {
            var id = schemeIds().getFirst();

            var history = history(id);

            assertThat(history.get("count").asInt()).isZero();
            assertThat(history.get("versions").isEmpty()).isTrue();
        }

        @Test
        void responseIsNotKept() {
            getHistory(schemeIds().getFirst())
                    .expectStatus()
                    .isOk()
                    .expectHeader()
                    .valueEquals("Cache-Control", "no-store");
        }
    }

    @Nested
    @DisplayName("starts with the schemes already held")
    class Loaded {

        // Fails when the published format changes and record_loaded_schemes() does not. A property that no scheme
        // has would be left out on both sides, so the test first checks that each property is there.
        @Test
        void asTheyArePublished() {
            fillEveryProperty();

            assertThat(recordLoaded()).isEqualTo(schemeIds().size());

            var properties = new HashSet<String>();
            for (var id : schemeIds()) {
                var versions = history(id).get("versions");
                assertThat(versions.size()).as(id).isEqualTo(1);
                assertThat(versions.at("/0/change").asString()).isEqualTo("loaded");
                assertThat(versions.at("/0/scheme").toString()).as(id).isEqualTo(published(id));
                assertThat(versions.at("/0/sourceType").asString()).isEqualTo("flagship-national");
                assertThat(versions.at("/0/checkedBy").asString()).isEqualTo("Example checker");
                addProperties(versions.at("/0/scheme"), "", properties);
            }
            assertThat(properties)
                    .containsExactlyInAnyOrderElementsOf(Stream.of(
                                    // The day its page was last found unchanged is not part of a version
                                    namesIn(Scheme.class, "").filter(name -> !name.equals("pageUnchangedOn")),
                                    namesIn(Areas.class, "areas/"),
                                    namesIn(Amount.class, "amount/"))
                            .flatMap(names -> names)
                            .toList());
        }

        @Test
        void onceForEachSchemeUnlessItChanges() {
            add();
            recordLoaded();

            // Nothing has changed, and the scheme added through the API has its own record
            assertThat(recordLoaded()).isZero();
            assertThat(history("new-grant").get("count").asInt()).isEqualTo(1);

            var id = schemeIds().getFirst();
            for (var change : List.of(
                    "update schemes set summary = 'Another summary' where id = :id",
                    "update schemes set checked_by = 'Another checker' where id = :id",
                    "update schemes set source_type = 'flagship-national' where id = :id",
                    "delete from scheme_eligibility where scheme_id = :id")) {
                assertThat(jdbcClient.sql(change).param("id", id).update()).isPositive();
                assertThat(recordLoaded()).as(change).isEqualTo(1);
            }
            assertThat(history(id).get("count").asInt()).isEqualTo(5);
        }

        @Test
        void onceWhenTwoRecordAtTheSameTime() throws Exception {
            var second = transactionTemplate.execute(_ -> {
                assertThat(recordLoaded()).isEqualTo(schemeIds().size());
                var other = CompletableFuture.supplyAsync(SchemeHistoryTest.this::recordLoaded);
                // The second is held up until the first is saved
                awaitBlocked(other);
                return other;
            });

            assertThat(second.get(10, TimeUnit.SECONDS)).isZero();
            assertThat(history(schemeIds().getFirst()).get("count").asInt()).isEqualTo(1);
        }

        // The time of a change is when it was recorded. Its transaction can begin long before, if it has to wait.
        @Test
        void withTheTimeEachWasRecorded() {
            transactionTemplate.executeWithoutResult(_ -> {
                jdbcClient.sql("select pg_sleep(0.05)").query().listOfRows();
                recordLoaded();
                assertThat(jdbcClient
                                .sql("select count(*) from scheme_changes where changed_at < now() + interval '50 ms'")
                                .query(Long.class)
                                .single())
                        .isZero();
            });
            assertThat(history(schemeIds().getFirst()).get("count").asInt()).isEqualTo(1);
        }

        // In a database of its own, taken to the version before, as Heroku's is when this is deployed.
        @Test
        void byTheMigration(
                @Value("${spring.datasource.url}") String url,
                @Value("${spring.datasource.username}") String username,
                @Value("${spring.datasource.password}") String password) {
            var ownUrl = url.replaceFirst("/funding_test\\b", "/before_history");
            assertThat(ownUrl).isNotEqualTo(url);
            var database = new DriverManagerDataSource(ownUrl, username, password);
            var client = JdbcClient.create(database);
            var flyway = Flyway.configure().dataSource(database).locations("classpath:db/migration");
            jdbcClient.sql("create database before_history").update();
            try {
                flyway.target("5").load().migrate();
                new ResourceDatabasePopulator(new ClassPathResource("db/example-schemes.sql")).execute(database);
                assertThat(count(client, "scheme_changes")).isZero();

                flyway.target("6").load().migrate();

                assertThat(count(client, "scheme_changes"))
                        .isPositive()
                        .isEqualTo(count(client, "schemes"))
                        .isEqualTo(count(client, "scheme_changes where change = 'loaded' and person is null"));

                // The copies from the TypeScript API called the function when the tables were not on the search path.
                client.sql("update schemes set name = 'Another name'").update();
                var elsewhere = new DriverManagerDataSource(
                        ownUrl + (ownUrl.contains("?") ? "&" : "?") + "currentSchema=information_schema",
                        username,
                        password);
                assertThat(JdbcClient.create(elsewhere)
                                .sql("select public.record_loaded_schemes()")
                                .query(Long.class)
                                .single())
                        .isEqualTo(count(client, "schemes"));
            } finally {
                jdbcClient.sql("drop database before_history with (force)").update();
            }
        }

        // Only a list changes, so the migration itself gives no scheme a new version.
        @Test
        void byMigrationThatChangesWhatSchemeSaysAndNoChangeCanBeSavedMeanwhile(
                @Value("${spring.datasource.url}") String url,
                @Value("${spring.datasource.username}") String username,
                @Value("${spring.datasource.password}") String password)
                throws SQLException {
            var ownUrl = url.replaceFirst("/funding_test\\b", "/county_change");
            assertThat(ownUrl).isNotEqualTo(url);
            var database = new DriverManagerDataSource(ownUrl, username, password);
            var client = JdbcClient.create(database);
            var flyway = Flyway.configure().dataSource(database);
            jdbcClient.sql("create database county_change").update();
            try {
                flyway.locations("classpath:db/migration").load().migrate();
                new ResourceDatabasePopulator(new ClassPathResource("db/example-schemes.sql")).execute(database);
                client.sql("delete from scheme_areas where scheme_id = 'example-growth-loan'")
                        .update();
                client.sql(
                                "insert into scheme_areas (scheme_id, area_code) values ('example-growth-loan', 'E10000003')")
                        .update();
                client.sql("select record_loaded_schemes()")
                        .query(Integer.class)
                        .single();
                assertThat(count(client, "scheme_changes")).isEqualTo(count(client, "schemes"));

                var changesCounty = flyway.locations("classpath:db/migration", "classpath:db/county-change")
                        .load();
                CompletableFuture<?> migration;
                try (var holdsMigrationUp = database.getConnection();
                        var changesScheme = database.getConnection()) {
                    holdsMigrationUp.createStatement().execute("select pg_advisory_lock(9000)");
                    migration = CompletableFuture.runAsync(changesCounty::migrate);
                    var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
                    while (!client.sql(
                                    "select exists (select from pg_locks where locktype = 'advisory' and not granted)")
                            .query(Boolean.class)
                            .single()) {
                        assertThat(System.nanoTime())
                                .as("the migration should be waiting")
                                .isLessThan(deadline);
                        LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(20));
                    }

                    // As SchemeWriter does before a change. The district is gone, and that is not saved yet.
                    changesScheme.createStatement().execute("set lock_timeout = '200ms'");
                    assertThatThrownBy(
                                    () -> changesScheme
                                            .createStatement()
                                            .execute(
                                                    "select id from schemes where id = 'example-growth-loan' for no key update"))
                            .hasMessageContaining("lock timeout");
                    assertThat(count(client, "scheme_changes")).isEqualTo(count(client, "schemes"));
                }
                migration.join();

                assertThat(count(client, "scheme_changes")).isEqualTo(count(client, "schemes") + 1);
                assertThat(client.sql(
                                        "select json_array_length(scheme #> '{areas,localAuthorities}') from scheme_changes "
                                                + "where scheme_id = 'example-growth-loan' order by id")
                                .query(Integer.class)
                                .list())
                        .containsExactly(5, 4);
            } finally {
                jdbcClient.sql("drop database county_change with (force)").update();
            }
        }

        private long count(JdbcClient client, String from) {
            return client.sql("select count(*) from " + from).query(Long.class).single();
        }

        private static Stream<String> namesIn(Class<? extends Record> format, String prefix) {
            return Stream.of(format.getRecordComponents()).map(property -> prefix + property.getName());
        }

        private static void addProperties(JsonNode json, String prefix, Set<String> properties) {
            for (var property : json.properties()) {
                properties.add(prefix + property.getKey());
                if (property.getValue().isObject()) {
                    addProperties(property.getValue(), property.getKey() + "/", properties);
                }
            }
        }

        // Gives every scheme a value for everything that its type can have.
        private void fillEveryProperty() {
            for (var sql : List.of(
                    """
                    update schemes s set who_can_apply = 'Who', application_url = 'https://www.example.com/apply',
                      status_checked_on = checked_on, next_round = 'Next', review_by = checked_on + 90,
                      replaced_by = (select min(id) from schemes other where other.id <> s.id),
                      source_type = 'flagship-national', checked_by = 'Example checker', amount_min = 1,
                      amount_max = 2000000000, closes_on = checked_on + 30, decision_time = 'Soon',
                      support_speed = (select min(code) from support_speeds), match_funding_required = false,
                      match_funding_percent = 50, premises_required = true, premises_tenure = 'either'""",
                    "delete from loan_details",
                    "delete from grant_details",
                    "delete from equity_details",
                    "insert into loan_details select id, type, 'Rate', 'Term', 'Fees' from schemes where type = 'loan'",
                    "insert into grant_details select id, type, 'Half', true, false from schemes where type = 'grant'",
                    "insert into equity_details select id, type, 'Venture', true, false from schemes where type = 'equity'",
                    "delete from scheme_areas",
                    // One of each level: a country, a region, a county and a district
                    "insert into scheme_areas select s.id, a.code from schemes s, "
                            + "(select distinct on (level) code from areas order by level, code) a")) {
                assertThat(jdbcClient.sql(sql).update()).as(sql).isNotNegative();
            }
            for (var list : Map.of(
                            "scheme_sectors", "sectors",
                            "scheme_purposes", "purposes",
                            "scheme_business_stages", "business_stages",
                            "scheme_legal_structures", "legal_structures",
                            "scheme_spend_types", "spend_types")
                    .entrySet()) {
                // Two, so that their order is checked
                jdbcClient.sql("delete from " + list.getKey()).update();
                jdbcClient
                        .sql(
                                "insert into %s select s.id, v.code from schemes s, (select code from %s order by code desc limit 2) v"
                                        .formatted(list.getKey(), list.getValue()))
                        .update();
            }
        }
    }

    // Waits until the database holds the call up. Without the lock it would finish instead.
    private void awaitBlocked(CompletableFuture<?> call) {
        long giveUp = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (jdbcClient
                        .sql("select count(*) from pg_locks where not granted")
                        .query(Long.class)
                        .single()
                == 0) {
            assertThat(call).as("the second call, which should be held up").isNotDone();
            assertThat(System.nanoTime()).as("time waited").isLessThan(giveUp);
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(20));
        }
    }

    private int recordLoaded() {
        return jdbcClient
                .sql("select record_loaded_schemes()")
                .query(Integer.class)
                .single();
    }

    private List<String> schemeIds() {
        return jdbcClient
                .sql("select id from schemes order by id")
                .query(String.class)
                .list();
    }

    private void add() {
        webTestClient
                .post()
                .uri("/v1/schemes")
                .headers(headers -> {
                    headers.setBearerAuth(
                            token().roles(Roles.WRITE).identifier("token-1").sign());
                    headers.set("X-Changed-By", PERSON);
                })
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(GRANT)
                .exchange()
                .expectStatus()
                .isCreated();
    }

    private WebTestClient.ResponseSpec getHistory(String id) {
        return webTestClient
                .get()
                .uri("/v1/schemes/" + id + "/history")
                .headers(setAuthorisation(Roles.WRITE))
                .exchange();
    }

    private JsonNode history(String id) {
        return jsonMapper.readTree(
                getHistory(id).expectStatus().isOk().expectBody().returnResult().getResponseBody());
    }

    private String published(String id) {
        return get("/v1/schemes/" + id)
                .expectStatus()
                .isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
    }
}
