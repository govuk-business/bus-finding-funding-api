package uk.gov.business.fundingdata.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.secondKey;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.token;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.unknownKey;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.integration.IntegrationTestBase;
import uk.gov.business.fundingdata.jpa.repository.SchemeWriter;

@DisplayName("Recording that a scheme's page has not changed")
class PageUnchangedTest extends IntegrationTestBase {

    private static final String SCHEME = "/v1/schemes/example-growth-loan";
    private static final String UNCHANGED = SCHEME + "/page-unchanged";

    // Worked out for each test, as a run of them could go past midnight
    private final LocalDate today = LocalDate.now(ZoneId.of("Europe/London"));
    private final LocalDate yesterday = today.minusDays(1);

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private SchemeWriter schemeWriter;

    @Nested
    @DisplayName("is secured")
    class Security {

        @Test
        void onlyTokenWithTheRoleCanRecordIt() {
            String body = body(url(), today.toString());
            for (var role : List.of(Roles.READ, Roles.WRITE, "BANANAS")) {
                expectProblem(send(token().roles(role).sign(), body), 403, "Not allowed");
            }
            // Refused before the request is read
            expectProblem(send(token().roles(Roles.READ).sign(), "not JSON"), 403, "Not allowed");
            // A developer's key cannot carry the role
            String developers =
                    token().roles(Roles.PAGE_UNCHANGED).signedWith(secondKey()).sign();
            expectProblem(send(developers, body), 401, "Token not recognised");
            // It could not be recorded who sent these
            expectProblem(
                    send(token().roles(Roles.PAGE_UNCHANGED).client(null).sign(), body), 401, "Token not recognised");
            expectProblem(
                    send(token().roles(Roles.PAGE_UNCHANGED).identifier(null).sign(), body),
                    401,
                    "Token not recognised");
            var noToken = webTestClient
                    .put()
                    .uri(UNCHANGED)
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(body)
                    .exchange();
            expectProblem(noToken, 401, "Token required");
            assertThat(scheme().has("pageUnchangedOn")).isFalse();
        }

        @Test
        void roleAllowsReadingAndNoOtherChange() {
            for (var uri : List.of("/v1/schemes", SCHEME, "/v1/lists")) {
                getWithToken(uri, pageToken()).expectStatus().isOk();
            }
            for (var uri : List.of(SCHEME + "/history", "/v1/scheme-origins")) {
                expectProblem(getWithToken(uri, pageToken()), 403, "Not allowed");
            }
            var changes = List.of(
                    Map.entry(HttpMethod.POST, "/v1/schemes"),
                    Map.entry(HttpMethod.PUT, SCHEME),
                    Map.entry(HttpMethod.POST, "/v1/scheme-changes"),
                    Map.entry(HttpMethod.DELETE, SCHEME),
                    Map.entry(HttpMethod.POST, UNCHANGED),
                    Map.entry(HttpMethod.PUT, UNCHANGED + "/more"));
            for (var change : changes) {
                var response = webTestClient
                        .method(change.getKey())
                        .uri(change.getValue())
                        .headers(headers -> headers.setBearerAuth(pageToken()))
                        .header("If-Match", version())
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(scheme().toString())
                        .exchange();
                expectProblem(response, 403, "Not allowed");
            }
        }

        @Test
        void tokenThatIsNotValidIsRefused() {
            String body = body(url(), today.toString());
            for (var token : List.of(
                    token().roles(Roles.PAGE_UNCHANGED)
                            .expiresIn(Duration.ofMinutes(-5))
                            .sign(),
                    token().roles(Roles.PAGE_UNCHANGED).issuer("someone-else").sign(),
                    token().roles(Roles.PAGE_UNCHANGED).audience("another-api").sign(),
                    token().roles(Roles.PAGE_UNCHANGED).signedWith(unknownKey()).sign())) {
                expectProblem(send(token, body), 401, "Token not recognised");
            }
            assertThat(scheme().has("pageUnchangedOn")).isFalse();
        }
    }

    @Nested
    @DisplayName("checks what is sent")
    class Validation {

        @Test
        void dayInTheFutureOrBeforeTheOneHeldIsRefused() {
            assertRefused(body(url(), today.plusDays(1).toString()), "/unchangedOn", "in-future");
            assertThat(scheme().has("pageUnchangedOn")).isFalse();

            send(url(), today).expectStatus().isNoContent();
            assertRefused(body(url(), yesterday.toString()), "/unchangedOn", "before-held");
            assertThat(scheme().get("pageUnchangedOn").asString()).isEqualTo(today.toString());
        }

        @Test
        void requestThatIsWrongIsRefused() {
            assertRefused(body("https://www.example.com/another-page", today.toString()), "/url", "other-page");
            assertRefused(body(url(), "30 December"), "/unchangedOn", "wrong-type");
            assertRefused("{\"url\": \"" + url() + "\"}", "/unchangedOn", "required");
            assertRefused("{\"unchangedOn\": \"" + today + "\"}", "/url", "required");
            expectProblem(send(pageToken(), "[]"), 400, "The request has problems")
                    .jsonPath("errors[0].code")
                    .isEqualTo("wrong-type");
            String extra = body(url(), today.toString()).replace("}", ", \"status\": \"closed-permanent\"}");
            assertRefused(extra, "/status", "unknown-property");
            assertThat(scheme().has("pageUnchangedOn")).isFalse();
        }

        @Test
        void schemeThatIsNotHeldIsNotFound() {
            var response = webTestClient
                    .put()
                    .uri("/v1/schemes/no-such-scheme/page-unchanged")
                    .headers(setAuthorisation(Roles.PAGE_UNCHANGED))
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(body(url(), today.toString()))
                    .exchange();
            expectProblem(response, 404, "Scheme not found");
        }

        @Test
        void everyProblemIsReportedTogether() {
            String body = """
                    {"url": "https://www.example.com/another-page", "unchangedOn": "%s", "status": "open"}""".formatted(today.plusDays(1));
            assertThat(json(expectProblem(send(pageToken(), body), 400, "The request has problems"))
                            .get("errors")
                            .valueStream()
                            .map(error -> error.get("code").asString()))
                    .containsExactlyInAnyOrder("other-page", "in-future", "unknown-property");
        }

        @Test
        void dayHeldForThePageItHasNowIsNotComparedWithOneForAnother() {
            send(url(), today).expectStatus().isNoContent();
            assertRefused(body("https://www.example.com/another-page", yesterday.toString()), "/url", "other-page");
        }

        @Test
        void requestThatIsNotJsonIsRefused() {
            for (var body : List.of("not JSON", "{\"url\": ")) {
                send(pageToken(), body).expectStatus().isBadRequest();
            }
            var response = webTestClient
                    .put()
                    .uri(UNCHANGED)
                    .headers(setAuthorisation(Roles.PAGE_UNCHANGED))
                    .contentType(MediaType.TEXT_PLAIN)
                    .bodyValue(body(url(), today.toString()))
                    .exchange();
            expectProblem(response, 415, "Unsupported media type");
        }
    }

    @Nested
    @DisplayName("works")
    class HappyPath {

        @Test
        void dayIsPublishedWithTheScheme() {
            assertThat(scheme().has("pageUnchangedOn")).isFalse();

            send(url(), yesterday).expectStatus().isNoContent().expectHeader().valueEquals("Cache-Control", "no-store");

            assertThat(scheme().get("pageUnchangedOn").asString()).isEqualTo(yesterday.toString());
            JsonNode listed = json(get("/v1/schemes"))
                    .get("schemes")
                    .valueStream()
                    .filter(scheme -> scheme.has("pageUnchangedOn"))
                    .toList()
                    .getFirst();
            assertThat(listed.get("id").asString()).isEqualTo("example-growth-loan");
        }

        @Test
        void clientAndTokenThatRecordedItAreHeld() {
            send(url(), yesterday).expectStatus().isNoContent();
            var id = UUID.randomUUID().toString();
            String next = token().roles(Roles.PAGE_UNCHANGED)
                    .client("funding-validator")
                    .identifier(id)
                    .sign();
            send(next, body(url(), today.toString())).expectStatus().isNoContent();

            Map<String, Object> held = jdbcClient
                    .sql("select service, token_id from scheme_pages_unchanged")
                    .query()
                    .singleRow();
            assertThat(held).containsEntry("service", "funding-validator").containsEntry("token_id", id);
        }

        @Test
        void nothingElseAboutTheSchemeChanges() {
            JsonNode before = scheme();
            String version = version();
            JsonNode history = history();

            send(url(), today).expectStatus().isNoContent();

            ObjectNode after = (ObjectNode) scheme();
            after.remove("pageUnchangedOn");
            assertThat(after).isEqualTo(before);
            assertThat(version()).isEqualTo(version);
            assertThat(history()).isEqualTo(history);
        }

        @Test
        void personWhoIsChangingTheSchemeCanStillSaveAndTheDayIsKept() {
            ObjectNode change = (ObjectNode) scheme();
            String version = version();

            send(url(), today).expectStatus().isNoContent();
            change.put("name", "Another name");
            change(change, version).expectStatus().isOk();

            assertThat(scheme().get("name").asString()).isEqualTo("Another name");
            assertThat(scheme().get("pageUnchangedOn").asString()).isEqualTo(today.toString());
            assertThat(history().toString()).contains("Another name").doesNotContain("pageUnchangedOn");
        }

        @Test
        void schemeCanBeSentBackWithTheDayButThatDoesNotSetIt() {
            send(url(), yesterday).expectStatus().isNoContent();
            ObjectNode change = (ObjectNode) scheme();
            String version = version();

            change(change, version).expectStatus().isOk();
            change.put("pageUnchangedOn", today.toString());
            change(change, version).expectStatus().isOk();

            assertThat(version()).isEqualTo(version);
            assertThat(scheme().get("pageUnchangedOn").asString()).isEqualTo(yesterday.toString());
        }

        @Test
        void dayIsNoLongerPublishedWhenTheSchemeHasAnotherPage() {
            send(url(), today).expectStatus().isNoContent();
            ObjectNode change = (ObjectNode) scheme();
            change.put("url", "https://www.example.com/another-page");
            change(change, version()).expectStatus().isOk();

            assertThat(scheme().has("pageUnchangedOn")).isFalse();
            // An earlier day for the new page is not held back by the day of the old one
            send("https://www.example.com/another-page", yesterday)
                    .expectStatus()
                    .isNoContent();
            assertThat(scheme().get("pageUnchangedOn").asString()).isEqualTo(yesterday.toString());
        }

        // Otherwise every migration would give the scheme a new version.
        @Test
        void migrationDoesNotTakeTheDayAsChange() {
            jdbcClient.sql("select record_loaded_schemes()").query().singleRow();
            JsonNode history = history();
            ObjectNode change = (ObjectNode) scheme();
            send(url(), today).expectStatus().isNoContent();

            assertThat(loaded()).isZero();
            assertThat(history()).isEqualTo(history);

            change.put("name", "Another name");
            change(change, version()).expectStatus().isOk();
            assertThat(loaded()).isZero();
        }

        @Test
        void sameDayCanBeSentAgain() {
            send(url(), today).expectStatus().isNoContent();
            send(url(), today).expectStatus().isNoContent();

            assertThat(scheme().get("pageUnchangedOn").asString()).isEqualTo(today.toString());
        }

        // The person's change is saved and not finished, so this waits. It must then see the page the scheme has now.
        @Test
        void waitsForChangeToTheSchemeToEnd() throws Exception {
            String old = url();
            var answer = transactionTemplate.execute(_ -> {
                assertThat(schemeWriter.lock("example-growth-loan")).isTrue();
                jdbcClient
                        .sql("update schemes set url = 'https://www.example.com/new' where id = 'example-growth-loan'")
                        .update();
                var request = CompletableFuture.supplyAsync(() -> send(old, today));
                awaitBlocked(request);
                return request;
            });

            expectProblem(answer.get(10, TimeUnit.SECONDS), 400, "The request has problems")
                    .jsonPath("errors[0].code")
                    .isEqualTo("other-page");
        }

        @Test
        void laterDayIsNotReplacedByAnEarlierOneSentAtTheSameMoment() throws Exception {
            String url = url();
            var answer = transactionTemplate.execute(_ -> {
                assertThat(schemeWriter.lock("example-growth-loan")).isTrue();
                jdbcClient
                        .sql("insert into scheme_pages_unchanged (scheme_id, url, unchanged_on, service, token_id) "
                                + "values ('example-growth-loan', :url, :today, 'funding-validator', 'a-token')")
                        .param("url", url)
                        .param("today", today)
                        .update();
                var request = CompletableFuture.supplyAsync(() -> send(url, yesterday));
                awaitBlocked(request);
                return request;
            });

            expectProblem(answer.get(10, TimeUnit.SECONDS), 400, "The request has problems")
                    .jsonPath("errors[0].code")
                    .isEqualTo("before-held");
        }
    }

    private void assertRefused(String body, String pointer, String code) {
        expectProblem(send(pageToken(), body), 400, "The request has problems")
                .jsonPath("errors.length()")
                .isEqualTo(1)
                .jsonPath("errors[0].pointer")
                .isEqualTo(pointer)
                .jsonPath("errors[0].code")
                .isEqualTo(code);
    }

    private WebTestClient.ResponseSpec send(String url, LocalDate unchangedOn) {
        return send(pageToken(), body(url, unchangedOn.toString()));
    }

    private WebTestClient.ResponseSpec send(String token, String body) {
        return webTestClient
                .put()
                .uri(UNCHANGED)
                .headers(headers -> headers.setBearerAuth(token))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange();
    }

    private WebTestClient.ResponseSpec change(JsonNode scheme, String version) {
        return webTestClient
                .put()
                .uri(SCHEME)
                .headers(setAuthorisation(Roles.WRITE))
                .header("If-Match", version)
                .header("X-Changed-By", "sam.jones@dsit.gov.uk")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(scheme.toString())
                .exchange();
    }

    private static String pageToken() {
        return token().roles(Roles.PAGE_UNCHANGED).sign();
    }

    private static String body(String url, String unchangedOn) {
        return "{\"url\": \"%s\", \"unchangedOn\": \"%s\"}".formatted(url, unchangedOn);
    }

    private String url() {
        return scheme().get("url").asString();
    }

    private JsonNode scheme() {
        return json(get(SCHEME));
    }

    private String version() {
        return String.valueOf(
                get(SCHEME).returnResult(String.class).getResponseHeaders().getETag());
    }

    private JsonNode history() {
        return json(getWithToken(SCHEME + "/history", token().roles(Roles.WRITE).sign()));
    }

    private int loaded() {
        return jdbcClient
                .sql("select record_loaded_schemes()")
                .query(Integer.class)
                .single();
    }

    private JsonNode json(WebTestClient.ResponseSpec response) {
        return jsonMapper.readTree(
                response.expectStatus().isOk().expectBody().returnResult().getResponseBody());
    }

    private JsonNode json(WebTestClient.BodyContentSpec body) {
        return jsonMapper.readTree(body.returnResult().getResponseBody());
    }

    private void awaitBlocked(CompletableFuture<?> request) {
        long giveUp = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (jdbcClient
                        .sql("select count(*) from pg_locks where not granted")
                        .query(Long.class)
                        .single()
                == 0) {
            assertThat(request).as("the request, which should be held up").isNotDone();
            assertThat(System.nanoTime()).as("time waited").isLessThan(giveUp);
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(20));
        }
    }
}
