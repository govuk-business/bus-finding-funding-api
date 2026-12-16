package uk.gov.business.fundingdata.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.secondKey;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.token;

import jakarta.persistence.Column;
import java.lang.reflect.Field;
import java.lang.reflect.RecordComponent;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.integration.IntegrationTestBase;
import uk.gov.business.fundingdata.jpa.SchemeEntity;
import uk.gov.business.fundingdata.jpa.repository.SchemeWriter;

@DisplayName("PUT /v1/schemes/{id}")
class ChangeSchemeTest extends IntegrationTestBase {

    private static final String PERSON = "sam.jones@dsit.gov.uk";
    private static final String OTHER_PERSON = "alex.smith@dsit.gov.uk";
    private static final String FIRST = "\"1\"";

    // Every property a loan can have, with its lists in the order they are published.
    private static final String LOAN = """
            {
              "id": "my-loan", "type": "loan", "name": "My Loan", "provider": "Example Lender",
              "summary": "Loans for growing businesses", "whoCanApply": "Small businesses",
              "url": "https://www.example.com/loan", "applicationUrl": "https://www.example.com/apply",
              "status": "open", "statusCheckedOn": "2026-12-02", "replacedBy": "example-growth-loan",
              "nextRound": "Spring", "checkedOn": "2026-12-01", "reviewBy": "2027-03-01",
              "areas": {"countries": ["Scotland", "Wales"], "regions": ["North West"], "localAuthorities": ["E07000008"]},
              "amount": {"min": 25000, "max": 250000},
              "sectors": ["construction", "manufacturing"], "purposes": ["grow-sales", "hire-staff"],
              "businessStages": ["established", "trading"], "legalStructures": ["limited-company", "partnership"],
              "spendTypes": ["capital", "revenue"], "closesOn": "2027-06-30", "supportSpeed": "1-to-3-months",
              "decisionTime": "About 6 weeks", "matchFundingRequired": true, "matchFundingPercent": 10,
              "premisesRequired": false, "premisesTenure": "either",
              "interestRate": "From 6% a year", "repaymentTerm": "1 to 5 years", "fees": "No fee",
              "eligibility": ["First", "Second", "Third"]
            }""";

    // The same loan, with a different value for every property that can change.
    private static final String EVERYTHING_CHANGED = """
            {
              "id": "my-loan", "type": "loan", "name": "Another name", "provider": "Another lender",
              "summary": "Another summary", "whoCanApply": "Any business",
              "url": "https://www.example.com/other", "applicationUrl": "https://www.example.com/other/apply",
              "status": "open-paused", "statusCheckedOn": "2026-12-10", "replacedBy": "example-closed-grant",
              "nextRound": "Summer", "checkedOn": "2026-12-09", "reviewBy": "2027-04-01",
              "areas": {"countries": ["England"], "regions": ["North East"], "localAuthorities": ["E08000003"]},
              "amount": {"min": 1, "max": 2},
              "sectors": ["manufacturing"], "purposes": ["grow-sales"],
              "businessStages": ["first-year", "pre-start"], "legalStructures": ["sole-trader"],
              "spendTypes": ["training"], "closesOn": "2027-07-30", "supportSpeed": "over-6-months",
              "decisionTime": "A week", "matchFundingRequired": false, "matchFundingPercent": 20,
              "premisesRequired": true, "premisesTenure": "own",
              "interestRate": "7%", "repaymentTerm": "2 years", "fees": "1%",
              "eligibility": ["Third", "First", "Fourth", "Second"]
            }""";

    private static final String SMALLEST = """
            {
              "id": "my-loan", "type": "loan", "name": "My Loan", "provider": "Example Lender",
              "summary": "Loans for growing businesses", "url": "https://www.example.com/loan",
              "status": "open", "checkedOn": "2026-12-01", "eligibility": ["First"]
            }""";

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private SchemeWriter schemeWriter;

    @BeforeEach
    void addLoan() {
        var loan = object(LOAN);
        loan.put("sourceType", "flagship-national");
        loan.put("checkedBy", "Example checker");
        loan.set("origin", object("{\"kind\": \"validator\", \"reference\": \"https://www.example.com/found-here\"}"));
        webTestClient
                .post()
                .uri("/v1/schemes")
                .headers(setAuthorisation(Roles.WRITE))
                .header("X-Changed-By", OTHER_PERSON)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(loan.toString())
                .exchange()
                .expectStatus()
                .isCreated();
    }

    @Nested
    @DisplayName("is secured")
    class Security {

        @Test
        void requestWithNoTokenIsRefused() {
            var response = webTestClient
                    .put()
                    .uri("/v1/schemes/my-loan")
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(EVERYTHING_CHANGED)
                    .exchange();

            expectProblem(response, 401, "Token required");
            assertNothingChanged();
        }

        @Test
        void tokenWithOnlyTheReadRoleIsRefusedBeforeTheRequestIsRead() {
            for (var body : List.of(EVERYTHING_CHANGED, "{}", "not JSON")) {
                expectProblem(
                        send(
                                "my-loan",
                                body,
                                FIRST,
                                PERSON,
                                token().roles(Roles.READ).sign()),
                        403,
                        "Not allowed");
            }
            assertNothingChanged();
        }

        @Test
        void writeRoleFromKeyThatCannotCarryItIsRefused() {
            var token = token().roles(Roles.WRITE).signedWith(secondKey()).sign();

            expectProblem(send("my-loan", EVERYTHING_CHANGED, FIRST, PERSON, token), 401, "Token not recognised");
            assertNothingChanged();
        }
    }

    @Nested
    @DisplayName("validates requests")
    class Validation {

        // Each request puts right the first thing that was wrong with the one before.
        @Test
        void checksAreMadeInTheOrderTheSpecificationGives() {
            var wrong = object(EVERYTHING_CHANGED).put("name", "").toString();

            var notJson = webTestClient
                    .put()
                    .uri("/v1/schemes/no-such-scheme")
                    .headers(setAuthorisation(Roles.WRITE))
                    .contentType(MediaType.TEXT_PLAIN)
                    .bodyValue("{")
                    .exchange();
            expectProblem(notJson, 415, "Unsupported media type");
            expectProblem(send("no-such-scheme", "{", null, null), 400, "Bad request");
            expectProblem(send("no-such-scheme", wrong, null, null), 400, "Person not given");
            expectProblem(send("no-such-scheme", wrong, null, PERSON), 428, "Version needed");
            expectProblem(send("no-such-scheme", wrong, "*", PERSON), 400, "Invalid version");
            expectProblem(send("no-such-scheme", wrong, "\"7\"", PERSON), 404, "Scheme not found");
            expectProblem(send("my-loan", wrong, "\"7\"", PERSON), 412, "Scheme has changed")
                    .jsonPath("detail")
                    .isEqualTo(
                            "The scheme has changed since you read it. Read it again and make your change to the new "
                                    + "copy. Nothing was saved");
            expectProblem(send("my-loan", wrong, FIRST, PERSON), 400, "The scheme has problems");
            assertNothingChanged();
        }

        @ParameterizedTest
        @ValueSource(
                strings = {"*", "1", "W/\"1\"", "\"1\", \"2\"", "\"01\"", "\"-1\"", "\"\"", "\"1", "\"9999999999\""})
        void versionThatCannotBeReadIsRefused(String ifMatch) {
            expectProblem(send("my-loan", EVERYTHING_CHANGED, ifMatch, PERSON), 400, "Invalid version");
            assertNothingChanged();
        }

        @Test
        void changeFromAnOutOfDateCopyIsRefused() {
            send("my-loan", LOAN.replace("My Loan", "Changed first"), FIRST, OTHER_PERSON)
                    .expectStatus()
                    .isOk();

            for (var version : List.of(FIRST, "\"0\"", "\"3\"")) {
                expectProblem(send("my-loan", EVERYTHING_CHANGED, version, PERSON), 412, "Scheme has changed");
            }

            assertThat(published().get("name").asString()).isEqualTo("Changed first");
            assertThat(changes()).hasSize(2);
        }

        // The other change is saved and not finished, so this one waits. It must then count the history afresh.
        @Test
        void changeMadeAtTheSameMomentAsAnotherIsRefused() throws Exception {
            var answer = transactionTemplate.execute(_ -> {
                assertThat(schemeWriter.lock("my-loan")).isTrue();
                jdbcClient
                        .sql("update schemes set name = 'Changed first' where id = 'my-loan'")
                        .update();
                jdbcClient
                        .sql(
                                "insert into scheme_changes (scheme_id, change, scheme) values ('my-loan', 'loaded', '{}')")
                        .update();
                var request = CompletableFuture.supplyAsync(() -> send("my-loan", EVERYTHING_CHANGED, FIRST, PERSON));
                awaitBlocked(request);
                return request;
            });

            expectProblem(answer.get(10, TimeUnit.SECONDS), 412, "Scheme has changed");
            assertThat(published().get("name").asString()).isEqualTo("Changed first");
            assertThat(changes()).hasSize(2);
        }

        // Two schemes that are each being changed to name the other must not hold each other up.
        @Test
        void schemeThatIsBeingChangedCanBeNamedAsReplacement() {
            transactionTemplate.executeWithoutResult(_ -> {
                assertThat(schemeWriter.lock("example-closed-grant")).isTrue();

                var request = CompletableFuture.supplyAsync(() ->
                        send("my-loan", LOAN.replace("example-growth-loan", "example-closed-grant"), FIRST, PERSON));

                assertThat(request)
                        .succeedsWithin(Duration.ofSeconds(10))
                        .satisfies(response -> response.expectStatus().isOk());
            });
        }

        @ParameterizedTest
        @CsvSource(
                delimiter = '|',
                value = {
                    "id     | \"another-loan\"                                          | /id     | id-mismatch",
                    "id     | \"example-growth-loan\"                                   | /id     | id-mismatch",
                    "id     | null                                                      | /id     | required",
                    "type   | \"grant\"                                                 | /type   | type-change",
                    "origin | {\"kind\": \"entered-by-hand\"}                           | /origin | origin-change",
                    "origin | {\"kind\": \"validator\", \"reference\": \"https://www.example.com/moved\"} | /origin | origin-change",
                    "origin | {\"kind\": \"workbook\", \"reference\": \"https://www.example.com/found-here\"} | /origin | origin-change",
                    "origin | {\"kind\": \"validator\"}                                 | /origin/reference | required",
                    "origin | \"validator\"                                             | /origin | wrong-type",
                    "sourceType | \"rumour\"                                            | /sourceType | not-on-list",
                    "replacedBy | \"my-loan\"                                           | /replacedBy | unknown-scheme",
                    "eligibility | []                                                   | /eligibility | required",
                    "extra  | 1                                                         | /extra  | unknown-property"
                })
        void whatCannotChangeAndTheRulesForNewSchemeAreChecked(
                String property, String value, String pointer, String code) {
            // With no details, so that another type is the only thing wrong
            var scheme = object(SMALLEST);
            scheme.set(property, jsonMapper.readTree(value));

            var errors = jsonMapper
                    .readTree(expectProblem(
                                    send("my-loan", scheme.toString(), FIRST, PERSON), 400, "The scheme has problems")
                            .returnResult()
                            .getResponseBody())
                    .get("errors");

            assertThat(errors).hasSize(1);
            assertThat(errors.get(0).get("pointer").asString()).isEqualTo(pointer);
            assertThat(errors.get(0).get("code").asString()).isEqualTo(code);
            assertNothingChanged();
        }

        // The details are right for the scheme that is held, so only the type is wrong.
        @Test
        void wrongTypeAndIdentifierAreEachReportedOnceAndNothingElseIsMissed() {
            var scheme =
                    object(LOAN).put("type", "grant").put("id", "another-loan").put("replacedBy", "my-loan");

            var errors = jsonMapper
                    .readTree(expectProblem(
                                    send("my-loan", scheme.toString(), FIRST, PERSON), 400, "The scheme has problems")
                            .returnResult()
                            .getResponseBody())
                    .get("errors");

            assertThat(errors.valueStream()
                            .map(error -> error.get("pointer").asString() + " "
                                    + error.get("code").asString()))
                    .containsExactlyInAnyOrder("/type type-change", "/id id-mismatch", "/replacedBy unknown-scheme");
            assertNothingChanged();
        }

        @Test
        void schemeCannotBePartlyChangedOrDeleted() {
            for (var method : List.of(HttpMethod.PATCH, HttpMethod.POST, HttpMethod.DELETE)) {
                var response = webTestClient
                        .method(method)
                        .uri("/v1/schemes/my-loan")
                        .headers(setAuthorisation(Roles.WRITE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(LOAN)
                        .exchange();
                expectProblem(response, 405, "Method not allowed");
            }
            assertNothingChanged();
        }

        @Test
        void changeThatCannotBeRecordedIsNotSaved() {
            jdbcClient
                    .sql("alter table scheme_changes add constraint refuse check (change <> 'changed')")
                    .update();
            try {
                send("my-loan", EVERYTHING_CHANGED, FIRST, PERSON)
                        .expectStatus()
                        .isEqualTo(500);
            } finally {
                jdbcClient
                        .sql("alter table scheme_changes drop constraint refuse")
                        .update();
            }
            assertNothingChanged();
        }
    }

    @Nested
    @DisplayName("works")
    class HappyPath {

        @Test
        void everyPropertyIsChangedAndReadBackAtOnce() {
            // So that none is missed when one is added to the published format
            assertThat(object(EVERYTHING_CHANGED).propertyNames())
                    .containsExactlyInAnyOrderElementsOf(object(LOAN).propertyNames());

            var response = send("my-loan", EVERYTHING_CHANGED, FIRST, PERSON)
                    .expectStatus()
                    .isOk()
                    .expectHeader()
                    .doesNotExist("ETag")
                    .expectHeader()
                    .valueEquals("Cache-Control", "no-store")
                    .expectBody()
                    .returnResult()
                    .getResponseBody();

            assertThat(jsonMapper.readTree(response)).isEqualTo(object(EVERYTHING_CHANGED));
            assertThat(published()).isEqualTo(object(EVERYTHING_CHANGED));
        }

        @Test
        void everyOptionalPropertyCanBeTakenOutAndPutBack() {
            change(SMALLEST, 1);
            assertThat(published()).isEqualTo(object(SMALLEST));

            change(LOAN, 2);
            assertThat(published()).isEqualTo(object(LOAN));
        }

        @Test
        void detailsAreChangedForEachType() {
            for (var details : Map.of(
                            "example-growth-loan", "{\"interestRate\": \"9%\"}",
                            "example-closed-grant",
                                    "{\"contribution\": \"Half\", \"paidInArrears\": true, \"subsidyControlApplies\": false}",
                            "example-growth-equity",
                                    "{\"investmentType\": \"Seed\", \"ownershipExchangeRequired\": true, \"followOnInvestmentAvailable\": false}")
                    .entrySet()) {
                var id = details.getKey();
                var scheme = (ObjectNode) read(id);
                scheme.setAll(object(details.getValue()));

                send(id, scheme.toString(), "\"0\"", PERSON).expectStatus().isOk();

                assertThat(read(id)).isEqualTo(scheme);
            }
        }

        // An import can leave a row with nothing in it.
        @Test
        void detailsAreChangedWhenTheirRowIsEmpty() {
            jdbcClient
                    .sql("update loan_details set interest_rate = null, repayment_term = null, fees = null "
                            + "where scheme_id = 'my-loan'")
                    .update();

            change(EVERYTHING_CHANGED, 1);
            assertThat(published()).isEqualTo(object(EVERYTHING_CHANGED));
        }

        @Test
        void changeIsRecordedInTheHistory() {
            var token = token().roles(Roles.WRITE)
                    .client("funding-admin")
                    .identifier("token-2")
                    .sign();
            send("my-loan", EVERYTHING_CHANGED, FIRST, PERSON, token)
                    .expectStatus()
                    .isOk();

            var versions = history();
            assertThat(versions).hasSize(2);
            var newest = versions.get(0);
            assertThat(newest.get("version").asInt()).isEqualTo(2);
            assertThat(newest.get("change").asString()).isEqualTo("changed");
            assertThat(newest.get("service").asString()).isEqualTo("funding-admin");
            assertThat(newest.get("tokenId").asString()).isEqualTo("token-2");
            assertThat(newest.get("person").asString()).isEqualTo(PERSON);
            assertThat(newest.get("scheme")).isEqualTo(object(EVERYTHING_CHANGED));
            assertThat(versions.get(1).get("person").asString()).isEqualTo(OTHER_PERSON);
            assertThat(versions.get(1).get("scheme")).isEqualTo(object(LOAN));
        }

        @Test
        void closingSchemeIsRecordedAsSuchAndItCanStillBeRead() {
            var scheme = object(LOAN).put("status", "closed-cyclical").put("statusCheckedOn", "2026-12-16");
            change(scheme.toString(), 1);
            assertThat(published()).isEqualTo(scheme);
            change(scheme.put("status", "closed-permanent").toString(), 2);
            change(scheme.put("name", "Closed loan").toString(), 3);
            change(scheme.put("status", "open").toString(), 4);

            assertThat(history()
                            .valueStream()
                            .map(version -> version.get("change").asString()))
                    .containsExactly("changed", "changed", "closed", "closed", "added");
        }

        // It is published with empty areas, which is not the same as none: none means the whole of the United Kingdom.
        @Test
        void schemeForCountyWithNoDistrictsCanBeOpenedToEveryone() {
            jdbcClient
                    .sql("insert into areas (code, name, level) values ('E10999999', 'Nowhere', 'county')")
                    .update();
            try {
                jdbcClient
                        .sql("delete from scheme_areas where scheme_id = 'my-loan'")
                        .update();
                jdbcClient
                        .sql("insert into scheme_areas (scheme_id, area_code) values ('my-loan', 'E10999999')")
                        .update();
                var scheme = (ObjectNode) jsonMapper.readTree(
                        get("/v1/schemes/my-loan").expectBody().returnResult().getResponseBody());
                assertThat(scheme.get("areas").isEmpty()).isTrue();

                send("my-loan", scheme.toString(), FIRST, PERSON).expectStatus().isOk();
                get("/v1/schemes/my-loan").expectHeader().valueEquals("ETag", FIRST);

                scheme.remove("areas");
                send("my-loan", scheme.toString(), FIRST, PERSON)
                        .expectStatus()
                        .isOk()
                        .expectBody()
                        .jsonPath("$.areas")
                        .doesNotExist();
                get("/v1/schemes/my-loan").expectHeader().valueEquals("ETag", "\"2\"");
            } finally {
                jdbcClient
                        .sql("delete from scheme_areas where area_code = 'E10999999'")
                        .update();
                jdbcClient.sql("delete from areas where code = 'E10999999'").update();
            }
        }

        // Whether a scheme has changed is decided by comparing it as published, and these. If a new column is neither,
        // a change to it would be saved with no record. Add it to the comparison in SchemeService, and then here.
        @Test
        void everythingThatCanBeSavedIsComparedToSeeWhetherItChanged() {
            var compared = Stream.concat(
                            Stream.of(Scheme.class.getRecordComponents()).map(RecordComponent::getName),
                            Stream.of("areaCodes", "amountMin", "amountMax", "sourceType", "checkedBy"))
                    .toList();
            var canBeSaved = Stream.of(SchemeEntity.class.getDeclaredFields())
                    .filter(field -> !field.isSynthetic())
                    .filter(field -> !field.isAnnotationPresent(Column.class)
                            || field.getAnnotation(Column.class).updatable())
                    .map(Field::getName);

            assertThat(canBeSaved).isNotEmpty().isSubsetOf(compared);
        }

        @Test
        void schemeThatIsTheSameIsNotRecorded() {
            var same = object(LOAN);
            same.putArray("sectors").add("manufacturing").add("construction");
            same.putObject("areas")
                    .setAll(object("{\"countries\": [\"Wales\", \"Scotland\"], \"regions\": [\"North West\"], "
                            + "\"localAuthorities\": [\"E07000008\"]}"));
            same.putNull("contribution");
            same.putNull("origin");
            same.put("checkedBy", "Example checker");

            for (var scheme : List.of(LOAN, same.toString())) {
                send("my-loan", scheme, FIRST, PERSON).expectStatus().isOk();
            }

            assertNothingChanged();
        }

        // What is read from the API can always be sent back, whatever an import put in the database.
        @Test
        void everyExampleSchemeCanBeSentBackAsItWasRead() {
            var ids = jdbcClient
                    .sql("select id from schemes where example")
                    .query(String.class)
                    .list();
            assertThat(ids).hasSizeGreaterThan(5);

            for (var id : ids) {
                var scheme = read(id);
                send(id, scheme.toString(), "\"0\"", PERSON).expectStatus().isOk();
                assertThat(read(id)).isEqualTo(scheme);
            }
            assertThat(changes()).hasSize(1);
        }

        @Test
        void whatIsNotPublishedIsKeptUnlessItIsSent() {
            change(EVERYTHING_CHANGED, 1);
            assertThat(notPublished()).containsExactly("flagship-national", "Example checker");

            change(
                    object(EVERYTHING_CHANGED)
                            .put("checkedBy", "Another checker")
                            .toString(),
                    2);
            assertThat(notPublished()).containsExactly("flagship-national", "Another checker");

            change(
                    object(EVERYTHING_CHANGED)
                            .putNull("sourceType")
                            .putNull("checkedBy")
                            .toString(),
                    3);
            assertThat(notPublished()).containsExactly(null, null);
            assertThat(history().get(1).get("checkedBy").asString()).isEqualTo("Another checker");
        }

        @Test
        void originIsLeftAsItWas() {
            var before = origin();
            change(EVERYTHING_CHANGED, 1);
            var withOrigin = object(LOAN);
            withOrigin.set("origin", before);
            change(withOrigin.toString(), 2);

            assertThat(origin()).isEqualTo(before);
            assertThat(before.get("reference").asString()).isEqualTo("https://www.example.com/found-here");
        }

        // A county is published as its districts, so what is sent does not say that it was a county.
        @Test
        void schemeForWholeCountyStaysSoUntilItsAreasChange() {
            jdbcClient
                    .sql("delete from scheme_areas where scheme_id = 'my-loan'")
                    .update();
            jdbcClient
                    .sql("insert into scheme_areas (scheme_id, area_code) values ('my-loan', 'E10000003')")
                    .update();
            var scheme = (ObjectNode) published();
            assertThat(scheme.at("/areas/localAuthorities")).hasSize(5);

            change(scheme.put("name", "Another name").toString(), 1);
            assertThat(areaCodes()).containsExactly("E10000003");

            scheme.putObject("areas").putArray("localAuthorities").add("E07000008");
            change(scheme.toString(), 2);
            assertThat(areaCodes()).containsExactly("E07000008");
            assertThat(published()).isEqualTo(scheme);
        }

        @Test
        void schemeMarkedAsAnExampleStaysSo() {
            var scheme = (ObjectNode) read("example-growth-loan");

            send("example-growth-loan", scheme.put("name", "Another name").toString(), "\"0\"", PERSON)
                    .expectStatus()
                    .isOk();

            assertThat(jdbcClient
                            .sql("select example from schemes where id = 'example-growth-loan'")
                            .query(Boolean.class)
                            .single())
                    .isTrue();
        }

        // The same number in every place a version is given.
        @Test
        void versionIsGivenWhenSchemeIsRead() {
            change(EVERYTHING_CHANGED, 1);

            get("/v1/schemes/my-loan").expectHeader().valueEquals("ETag", "\"2\"");
            assertThat(history().get(0).get("version").asInt()).isEqualTo(2);
            assertThat(origins().get("version").asInt()).isEqualTo(2);
        }

        // Otherwise a client would never be sent a property that was added to the published format.
        @Test
        void schemeIsAlwaysSentInFullEvenToClientThatHasThisVersion() {
            var body = webTestClient
                    .get()
                    .uri("/v1/schemes/my-loan")
                    .headers(setAuthorisation())
                    .header("If-None-Match", FIRST)
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectHeader()
                    .valueEquals("ETag", FIRST)
                    .expectBody()
                    .returnResult()
                    .getResponseBody();

            assertThat(jsonMapper.readTree(body)).isEqualTo(object(LOAN));
        }
    }

    private void change(String scheme, int version) {
        send("my-loan", scheme, "\"" + version + "\"", PERSON).expectStatus().isOk();
        get("/v1/schemes/my-loan").expectHeader().valueEquals("ETag", "\"" + (version + 1) + "\"");
    }

    private WebTestClient.ResponseSpec send(String id, String body, @Nullable String ifMatch, @Nullable String person) {
        return send(id, body, ifMatch, person, token().roles(Roles.WRITE).sign());
    }

    private WebTestClient.ResponseSpec send(
            String id, String body, @Nullable String ifMatch, @Nullable String person, String token) {
        return webTestClient
                .put()
                .uri("/v1/schemes/" + id)
                .headers(headers -> {
                    headers.setBearerAuth(token);
                    if (ifMatch != null) {
                        headers.set("If-Match", ifMatch);
                    }
                    if (person != null) {
                        headers.set("X-Changed-By", person);
                    }
                })
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange();
    }

    private void assertNothingChanged() {
        get("/v1/schemes/my-loan").expectHeader().valueEquals("ETag", FIRST);
        assertThat(published()).isEqualTo(object(LOAN));
        assertThat(changes()).hasSize(1);
    }

    private JsonNode published() {
        return read("my-loan");
    }

    private JsonNode read(String id) {
        return json(get("/v1/schemes/" + id));
    }

    private JsonNode history() {
        return json(getWithToken(
                        "/v1/schemes/my-loan/history",
                        token().roles(Roles.WRITE).sign()))
                .get("versions");
    }

    private JsonNode origins() {
        return json(getWithToken(
                        "/v1/scheme-origins?id=my-loan",
                        token().roles(Roles.WRITE).sign()))
                .at("/schemes/0");
    }

    private JsonNode origin() {
        return origins().get("origin");
    }

    private JsonNode json(WebTestClient.ResponseSpec response) {
        return jsonMapper.readTree(
                response.expectStatus().isOk().expectBody().returnResult().getResponseBody());
    }

    private ObjectNode object(String json) {
        return (ObjectNode) jsonMapper.readTree(json);
    }

    private List<@Nullable Object> notPublished() {
        return jdbcClient
                .sql("select source_type, checked_by from schemes where id = 'my-loan'")
                .query((rs, _) ->
                        Arrays.<@Nullable Object>asList(rs.getString("source_type"), rs.getString("checked_by")))
                .single();
    }

    private List<String> areaCodes() {
        return jdbcClient
                .sql("select area_code from scheme_areas where scheme_id = 'my-loan'")
                .query(String.class)
                .list();
    }

    private List<Map<String, Object>> changes() {
        return jdbcClient
                .sql("select * from scheme_changes order by id")
                .query()
                .listOfRows();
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
