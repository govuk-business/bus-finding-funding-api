package uk.gov.business.fundingdata.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.secondKey;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.token;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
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
import uk.gov.business.fundingdata.integration.IntegrationTestBase;

@DisplayName("POST /v1/scheme-changes")
class ChangeSetTest extends IntegrationTestBase {

    private static final String PERSON = "sam.jones@dsit.gov.uk";
    private static final String CHECK = "check-only";
    private static final String SAVE = "save";

    // The example schemes have this origin and no history, so they are at version 0.
    private static final String WORKBOOK = "one-platform-workbook";
    private static final String HELD = "example-growth-loan";
    private static final String ALSO_HELD = "example-closed-grant";

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Nested
    @DisplayName("is secured")
    class Security {

        @Test
        void requestWithNoTokenIsRefused() {
            var response = webTestClient
                    .post()
                    .uri("/v1/scheme-changes")
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(set(SAVE, item(scheme("new-loan"), null)))
                    .exchange();

            expectProblem(response, 401, "Token required");
            assertNothingSaved();
        }

        @Test
        void tokenThatCanOnlyReadIsRefused() {
            for (var mode : List.of(CHECK, SAVE)) {
                var readOnly = token().roles(Roles.READ).sign();
                expectProblem(send(set(mode, item(scheme("new-loan"), null)), PERSON, readOnly), 403, "Not allowed");
            }
            assertNothingSaved();
        }

        @Test
        void writeRoleFromKeyThatCannotCarryItIsRefused() {
            var token = token().roles(Roles.WRITE).signedWith(secondKey()).sign();

            expectProblem(send(set(SAVE, item(scheme("new-loan"), null)), PERSON, token), 401, "Token not recognised");
            assertNothingSaved();
        }
    }

    @Nested
    @DisplayName("checks the request")
    class Validation {

        @ParameterizedTest
        @ValueSource(strings = {"", "not an address", "sam.jones"})
        void personMustBeGiven(String person) {
            expectProblem(
                    send(set(CHECK, item(scheme("new-loan"), null)), person.isEmpty() ? null : person),
                    400,
                    "Person not given");
            assertNothingSaved();
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', textBlock = """
                {"origin": {"kind": "workbook", "reference": "w"}, "changes": []}  | /mode required, /changes empty-set
                {"mode": "save", "changes": []}                                    | /origin required, /changes empty-set
                {"mode": "save", "origin": {"kind": "workbook", "reference": "w"}} | /changes required
                {"mode": "try", "origin": {"kind": "validator", "reference": "https://x.uk"}, "changes": {}} | /mode not-on-list, /origin/kind not-on-list, /changes wrong-type
                {"mode": "save", "origin": {"kind": "workbook", "reference": "w ", "page": 1}, "changes": []} | /origin/reference pattern, /origin/page unknown-property, /changes empty-set
                {"mode": "save", "origin": {"kind": "workbook"}, "changes": [], "person": "Sam"} | /origin/reference required, /changes empty-set, /person unknown-property
                {"mode": "check-only", "origin": {"kind": "workbook", "reference": "w"}, "changes": [1, {}, {"scheme": "a"}, {"scheme": null, "version": "1", "row": 2}]} | /changes/0 wrong-type, /changes/1/scheme required, /changes/2/scheme wrong-type, /changes/3/version wrong-type, /changes/3/scheme required, /changes/3/row unknown-property
                """)
        void setMustBeComplete(String set, String expected) {
            assertThat(problems(send(set, PERSON), 400, "The set has problems"))
                    .containsExactlyInAnyOrder(expected.split(", "));
            assertNothingSaved();
        }

        @Test
        void setMustBeAnObject() {
            var response = send("[]", PERSON);

            expectProblem(response, 400, "The set has problems")
                    .jsonPath("$.detail")
                    .isEqualTo("1 problem. Nothing was saved")
                    .jsonPath("$.errors[0].code")
                    .isEqualTo("wrong-type");
        }

        @Test
        void setCanHoldOneThousandSchemesAndNoMore() {
            var items = IntStream.rangeClosed(0, 1000)
                    .mapToObj(number -> item(scheme("new-" + number), null))
                    .toList();

            assertThat(problems(send(set(SAVE, items), PERSON), 400, "The set has problems"))
                    .containsExactly("/changes too-many");
            assertNothingSaved();

            var saved = json(send(set(SAVE, items.subList(0, 1000)), PERSON));
            assertThat(saved.at("/counts/added").asInt()).isEqualTo(1000);
            assertThat(count("schemes")).isEqualTo(1011);
            assertThat(count("scheme_changes")).isEqualTo(1000);
        }

        @ParameterizedTest
        @ValueSource(strings = {CHECK, SAVE})
        void everyProblemWithEverySchemeIsReportedAndNothingIsSaved(String mode) {
            var changed = read(HELD);
            changed.put("type", "grant")
                    .put("name", "")
                    .putObject("amount")
                    .put("min", 2)
                    .put("max", 1);
            var added = scheme("new-loan");
            added.put("url", "http://www.example.com")
                    .put("contribution", "Half")
                    .remove("summary");
            var noIdentifier = scheme("Not An ID");
            noIdentifier.put("status", "shut");

            var response = send(
                    set(
                            mode,
                            item(scheme("good-loan"), null),
                            item(changed, 0),
                            item(added, null),
                            item(noIdentifier, null)),
                    PERSON);

            var problem = json(expectProblem(response, 400, "The set has problems"));
            assertThat(problem.get("detail").asString()).isEqualTo("8 problems. Nothing was saved");
            assertThat(problem.get("errors")
                            .valueStream()
                            .map(error -> (error.has("schemeId")
                                            ? error.get("schemeId").asString()
                                            : "-")
                                    + " " + error.get("pointer").asString() + " "
                                    + error.get("code").asString()))
                    .containsExactlyInAnyOrder(
                            HELD + " /changes/1/scheme/type type-change",
                            HELD + " /changes/1/scheme/name empty",
                            HELD + " /changes/1/scheme/amount/min min-above-max",
                            "new-loan /changes/2/scheme/url https-only",
                            "new-loan /changes/2/scheme/contribution only-for-type",
                            "new-loan /changes/2/scheme/summary required",
                            "- /changes/3/scheme/id pattern",
                            "- /changes/3/scheme/status not-on-list");
            assertNothingSaved();
        }

        // It is not taken for a new scheme, or for one that has changed, even when another scheme in the set has
        // changed.
        @Test
        void versionThatIsNotNumberIsReportedAsThat() {
            json(send(set(SAVE, item(read(HELD).put("name", "Changed"), 0)), PERSON));
            var text = item(read(ALSO_HELD), null);
            text.put("version", "0");

            for (var mode : List.of(CHECK, SAVE)) {
                assertThat(problems(
                                send(
                                        set(mode, text, item(read("example-hiring-grant"), -1), item(read(HELD), 0)),
                                        PERSON),
                                400,
                                "The set has problems"))
                        .containsExactly("/changes/0/version wrong-type", "/changes/1/version out-of-range");
            }
        }

        @Test
        void summarySaysHowManySchemesHaveProblems() {
            var two = send(
                    set(
                            SAVE,
                            item(scheme("a-loan").put("status", "shut").put("type", "gift"), null),
                            item(scheme("b-loan").put("status", "shut"), null)),
                    PERSON);

            expectProblem(two, 400, "The set has problems")
                    .jsonPath("$.detail")
                    .isEqualTo("3 problems in 2 schemes. Nothing was saved");
        }

        // Problems with the set are not a reason to say nothing about the schemes.
        @Test
        void problemsWithTheSetAndWithItsSchemesAreReportedTogether() {
            var set = object(set(SAVE, item(scheme("new-loan").put("status", "shut"), null)));
            set.put("extra", true).putObject("origin").put("kind", "workbook");

            assertThat(problems(send(set.toString(), PERSON), 400, "The set has problems"))
                    .containsExactlyInAnyOrder(
                            "/extra unknown-property",
                            "/origin/reference required",
                            "/changes/0/scheme/status not-on-list");
        }

        @Test
        void schemeCannotSayWhereItCameFrom() {
            var scheme = scheme("new-loan");
            scheme.putObject("origin").put("kind", "workbook").put("reference", WORKBOOK);

            assertThat(problems(send(set(SAVE, item(scheme, null)), PERSON), 400, "The set has problems"))
                    .containsExactly("/changes/0/scheme/origin unknown-property");
        }

        @Test
        void schemeCanBeInTheSetOnlyOnce() {
            assertThat(problems(
                            send(
                                    set(SAVE, item(read(HELD), 0), item(scheme("new"), null), item(read(HELD), 0)),
                                    PERSON),
                            400,
                            "The set has problems"))
                    .containsExactly("/changes/2/scheme/id duplicate-scheme");
            assertNothingSaved();
        }

        @ParameterizedTest
        @ValueSource(strings = {CHECK, SAVE})
        void schemeFromAnotherSourceCannotBeChanged(String mode) {
            jdbcClient
                    .sql("update schemes set origin_reference = 'another-workbook' where id = :id")
                    .param("id", HELD)
                    .update();
            jdbcClient
                    .sql("update schemes set origin_kind = 'entered-by-hand', origin_reference = null where id = :id")
                    .param("id", ALSO_HELD)
                    .update();

            assertThat(problems(
                            send(set(mode, item(read(HELD), 0), item(read(ALSO_HELD), 0)), PERSON),
                            400,
                            "The set has problems"))
                    .containsExactly("/changes/0/scheme/id other-origin", "/changes/1/scheme/id other-origin");
        }

        // A copy from the old API removes a scheme and keeps its history.
        @ParameterizedTest
        @ValueSource(strings = {CHECK, SAVE})
        void identifierOfSchemeThatIsNoLongerHeldCannotBeUsed(String mode) {
            json(send(set(SAVE, item(scheme("new-loan"), null)), PERSON));
            jdbcClient.sql("delete from schemes where id = 'new-loan'").update();

            assertThat(problems(send(set(mode, item(scheme("new-loan"), null)), PERSON), 400, "The set has problems"))
                    .containsExactly("/changes/0/scheme/id identifier-used");
            assertThat(count("scheme_changes")).isEqualTo(1);
        }

        @Test
        void versionOfSchemeThatDoesNotExistIsRefusedWhenSaving() {
            var set = set(SAVE, item(scheme("new-loan"), 3));

            assertThat(problems(send(set, PERSON), 400, "The set has problems"))
                    .containsExactly("/changes/0/version not-found");
            assertNothingSaved();
            assertThat(outcomes(json(send(set.replace(SAVE, CHECK), PERSON)))).containsExactly("new-loan added");
        }

        // The rules are not checked: the person must look again at what they are changing in any case.
        @Test
        void schemesThatHaveChangedSinceTheCheckAreAllNamed() {
            json(send(set(SAVE, item(read(HELD).put("name", "Changed"), 0), item(scheme("taken"), null)), PERSON));
            var before = count("scheme_changes");

            var response = send(
                    set(
                            SAVE,
                            item(read(ALSO_HELD).put("name", "New name"), 0),
                            item(read(HELD).put("status", "shut"), 0),
                            item(scheme("taken"), null)),
                    PERSON);

            expectProblem(response, 412, "Schemes have changed").json("""
                    {
                      "detail": "2 schemes have changed since the set was checked. Check the set again. Nothing was saved",
                      "errors": [
                        {"schemeId": "example-growth-loan", "pointer": "/changes/1/version", "code": "out-of-date",
                          "detail": "This scheme is now at version 1, not 0"},
                        {"schemeId": "taken", "pointer": "/changes/2", "code": "already-exists",
                          "detail": "This scheme was new when the set was checked. Someone has since added a scheme with the same ID"}
                      ]
                    }""");
            assertThat(read(ALSO_HELD).get("name").asString()).isNotEqualTo("New name");
            assertThat(count("scheme_changes")).isEqualTo(before);
        }

        @Test
        void replacementMustExistOrBeInTheSet() {
            var scheme = scheme("new-loan").put("replacedBy", "not-there");
            var itself = scheme("new-grant").put("replacedBy", "new-grant");

            assertThat(problems(
                            send(set(SAVE, item(scheme, null), item(itself, null)), PERSON),
                            400,
                            "The set has problems"))
                    .containsExactly(
                            "/changes/0/scheme/replacedBy unknown-scheme",
                            "/changes/1/scheme/replacedBy unknown-scheme");
        }

        @Test
        void setMustBeSentAsJsonThatCanBeRead() {
            expectProblem(send("{\"mode\": ", PERSON), 400, "Bad request");
            var response = webTestClient
                    .post()
                    .uri("/v1/scheme-changes")
                    .headers(setAuthorisation(Roles.WRITE))
                    .header("X-Changed-By", PERSON)
                    .contentType(MediaType.TEXT_PLAIN)
                    .bodyValue(set(SAVE, item(scheme("new-loan"), null)))
                    .exchange();
            expectProblem(response, 415, "Unsupported media type");
            assertNothingSaved();
        }

        @Test
        void setsCannotBeRead() {
            var response = webTestClient
                    .method(HttpMethod.GET)
                    .uri("/v1/scheme-changes")
                    .headers(setAuthorisation(Roles.WRITE))
                    .exchange();

            expectProblem(response, 405, "Method not allowed");
        }
    }

    @Nested
    @DisplayName("works")
    class HappyPath {

        @Test
        void setIsCheckedAndThenSaved() {
            var changed = read(HELD);
            changed.put("name", "Another name")
                    .put("sourceType", "flagship-national")
                    .put("closesOn", "2027-06-30");
            changed.putObject("amount").put("min", 5);
            var closed = read("example-hiring-grant");
            closed.put("status", "closed-permanent").put("replacedBy", "new-loan");
            var same = read(ALSO_HELD);
            var items =
                    List.of(item(changed, null), item(scheme("new-loan"), null), item(closed, null), item(same, null));

            var response = send(set(CHECK, items), PERSON);
            response.expectHeader().valueEquals("Cache-Control", "no-store");
            var check = json(response);

            assertThat(check.get("mode").asString()).isEqualTo(CHECK);
            assertThat(check.get("saved").asBoolean()).isFalse();
            assertThat(check.has("changeSetId")).isFalse();
            assertThat(check.get("counts")).isEqualTo(object("""
                    {"added": 1, "changed": 1, "closed": 1, "unchanged": 1}"""));
            assertThat(check.get("results")).isEqualTo(jsonMapper.readTree("""
                    [
                      {"id": "example-growth-loan", "outcome": "changed", "version": 0,
                        "changedProperties": ["name", "amount", "closesOn", "sourceType"]},
                      {"id": "new-loan", "outcome": "added"},
                      {"id": "example-hiring-grant", "outcome": "closed", "version": 0,
                        "changedProperties": ["status", "replacedBy"]},
                      {"id": "example-closed-grant", "outcome": "unchanged", "version": 0}
                    ]"""));
            assertThat(check.get("notInSet")).hasSize(8);
            assertThat(check.at("/notInSet/0")).isEqualTo(object("""
                    {"id": "example-government-backed-loan", "name": "%s", "status": "open", "version": 0,
                      "origin": {"kind": "workbook", "reference": "one-platform-workbook"}}""".formatted(
                            read("example-government-backed-loan").get("name").asString())));
            assertNothingSaved();

            var save = json(send(set(SAVE, withVersions(items, check)), PERSON));

            assertThat(save.get("saved").asBoolean()).isTrue();
            assertThat(save.get("counts")).isEqualTo(check.get("counts"));
            assertThat(save.get("notInSet")).isEqualTo(check.get("notInSet"));
            assertThat(save.get("results")
                            .valueStream()
                            .map(result -> result.path("newVersion").asInt(0)))
                    .containsExactly(1, 1, 1, 0);
            save.get("results").forEach(result -> ((ObjectNode) result).remove("newVersion"));
            assertThat(save.get("results")).isEqualTo(check.get("results"));

            changed.remove("sourceType");
            assertThat(read(HELD)).isEqualTo(changed);
            assertThat(read("new-loan")).isEqualTo(scheme("new-loan"));
            assertThat(read("example-hiring-grant")).isEqualTo(closed);
            assertThat(changes())
                    .extracting(change -> change.get("scheme_id") + " " + change.get("change"))
                    .containsExactlyInAnyOrder(HELD + " changed", "new-loan added", "example-hiring-grant closed");
            assertThat(changes())
                    .allSatisfy(change -> assertThat(change)
                            .containsEntry("person", PERSON)
                            .hasEntrySatisfying(
                                    "change_set_id",
                                    id -> assertThat(id)
                                            .hasToString(save.get("changeSetId").asString())));
            var history = json(getWithToken(
                    "/v1/schemes/new-loan/history", token().roles(Roles.WRITE).sign()));
            assertThat(history.at("/versions/0/changeSetId")).isEqualTo(save.get("changeSetId"));
        }

        @Test
        void everySchemeCanBeSentBackAsItWasReadAndNothingIsRecorded() {
            var items = json(get("/v1/schemes"))
                    .get("schemes")
                    .valueStream()
                    .map(scheme -> item(scheme, 0))
                    .toList();

            var saved = json(send(set(SAVE, items), PERSON));

            assertThat(saved.get("saved").asBoolean()).isTrue();
            assertThat(saved.at("/counts/unchanged").asInt()).isEqualTo(11);
            assertThat(saved.has("changeSetId")).isFalse();
            assertThat(saved.get("notInSet")).isEmpty();
            assertThat(count("scheme_changes")).isZero();
        }

        // It is recorded beside the scheme by the service that reads its page: see PageUnchangedTest.
        @Test
        void dayThePageWasLastFoundUnchangedIsNeverPartOfChange() {
            jdbcClient
                    .sql(
                            "insert into scheme_pages_unchanged (scheme_id, url, unchanged_on, service, token_id) "
                                    + "select id, url, '2026-12-01', 'funding-validator', 'a-token' from schemes where id = :id")
                    .param("id", HELD)
                    .update();
            ObjectNode scheme = read(HELD);
            assertThat(scheme.get("pageUnchangedOn").asString()).isEqualTo("2026-12-01");

            // Sent back as it was read, with another day, and without one
            for (var sent : List.of(
                    scheme.deepCopy(),
                    scheme.deepCopy().put("pageUnchangedOn", "2026-12-02"),
                    scheme.deepCopy().without("pageUnchangedOn"))) {
                assertThat(outcomes(json(send(set(SAVE, item(sent, 0)), PERSON))))
                        .containsExactly(HELD + " unchanged");
            }

            var renamed = json(send(set(SAVE, item(scheme.put("name", "Another name"), 0)), PERSON));
            assertThat(renamed.at("/results/0/changedProperties")).hasToString("[\"name\"]");
            assertThat(read(HELD).get("pageUnchangedOn").asString()).isEqualTo("2026-12-01");

            scheme.put("url", "https://www.example.com/another-page");
            var moved = json(send(set(SAVE, item(scheme, 1)), PERSON));
            assertThat(moved.at("/results/0/changedProperties")).hasToString("[\"url\"]");
            assertThat(read(HELD).has("pageUnchangedOn")).isFalse();
            assertThat(changes())
                    .hasSize(2)
                    .allSatisfy(change ->
                            assertThat(String.valueOf(change.get("scheme"))).doesNotContain("pageUnchangedOn"));
        }

        @Test
        void setCanBeSentAgainAndNothingMoreIsRecorded() {
            var items = List.of(item(read(HELD).put("name", "Changed"), null), item(scheme("new-loan"), null));
            for (int round = 0; round < 3; round++) {
                var check = json(send(set(CHECK, items), PERSON));
                json(send(set(SAVE, withVersions(items, check)), PERSON));
            }

            assertThat(count("scheme_changes")).isEqualTo(2);
        }

        // The database needs a scheme to be there before another can name it.
        @Test
        void newSchemesCanReplaceEachOtherInAnyOrder() {
            var first = scheme("a-loan").put("replacedBy", "b-loan");
            var second = scheme("b-loan").put("replacedBy", "a-loan");
            var third = scheme("c-loan").put("replacedBy", HELD);
            var held = read(HELD).put("replacedBy", "c-loan");

            json(send(set(SAVE, item(held, 0), item(third, null), item(second, null), item(first, null)), PERSON));

            assertThat(read("a-loan")).isEqualTo(first);
            assertThat(read("b-loan")).isEqualTo(second);
            assertThat(read("c-loan")).isEqualTo(third);
            assertThat(read(HELD)).isEqualTo(held);
            assertThat(changes())
                    .filteredOn(change -> change.get("scheme_id").equals("a-loan"))
                    .singleElement()
                    .satisfies(change ->
                            assertThat(object(change.get("scheme").toString())).isEqualTo(first));
        }

        @Test
        void schemesOfAnotherWorkbookAreNotListed() {
            var set = object(set(SAVE, item(scheme("new-loan"), null)));
            set.putObject("origin").put("kind", "workbook").put("reference", "another-workbook");

            var saved = json(send(set.toString(), PERSON));

            assertThat(saved.get("notInSet")).isEmpty();
            assertThat(jdbcClient
                            .sql("select origin_reference from schemes where id = 'new-loan'")
                            .query(String.class)
                            .single())
                    .isEqualTo("another-workbook");
        }

        @Test
        void whatIsNotPublishedIsKeptUnlessItIsSent() {
            jdbcClient
                    .sql("update schemes set source_type = 'flagship-national', checked_by = 'Someone' where id = :id")
                    .param("id", HELD)
                    .update();

            var kept = json(send(set(CHECK, item(read(HELD), null)), PERSON));
            var cleared = json(send(set(CHECK, item(read(HELD).putNull("checkedBy"), null)), PERSON));

            assertThat(outcomes(kept)).containsExactly(HELD + " unchanged");
            assertThat(cleared.at("/results/0/changedProperties").toString()).isEqualTo("[\"checkedBy\"]");
        }

        @Test
        void nothingIsSavedIfAnyChangeCannotBeRecorded() {
            jdbcClient
                    .sql("alter table scheme_changes add constraint refuse check (scheme_id <> 'new-loan')")
                    .update();
            try {
                send(set(SAVE, item(read(HELD).put("name", "Changed"), 0), item(scheme("new-loan"), null)), PERSON)
                        .expectStatus()
                        .is5xxServerError();
            } finally {
                jdbcClient
                        .sql("alter table scheme_changes drop constraint refuse")
                        .update();
            }
            assertNothingSaved();
        }

        // Each waits for the one before, and then finds that the schemes have changed.
        @Test
        void onlyOneOfSeveralSetsSentAtOnceIsSaved() {
            var forwards = List.of(
                    item(read(HELD).put("name", "One"), 0), item(read(ALSO_HELD).put("name", "One"), 0));
            var backwards = List.of(
                    item(read(ALSO_HELD).put("name", "Two"), 0), item(read(HELD).put("name", "Two"), 0));

            var statuses = Stream.of(forwards, backwards, forwards, backwards, forwards, backwards)
                    .map(items -> CompletableFuture.supplyAsync(() -> status(send(set(SAVE, items), PERSON))))
                    .toList()
                    .stream()
                    .map(CompletableFuture::join)
                    .sorted()
                    .toList();

            assertThat(statuses).containsExactly(200, 412, 412, 412, 412, 412);
            assertThat(read(HELD).get("name")).isEqualTo(read(ALSO_HELD).get("name"));
            assertThat(count("scheme_changes")).isEqualTo(2);
        }

        // The other request has added the scheme, and it cannot be seen yet. The set is tried again once it can.
        @ParameterizedTest
        @CsvSource({CHECK + ", 200", SAVE + ", 412"})
        void schemeAddedByAnotherRequestAtTheSameMomentIsFound(String mode, int expected) {
            var request = new CompletableFuture<Integer>();
            transactionTemplate.executeWithoutResult(_ -> {
                jdbcClient.sql("""
                        insert into schemes (id, type, name, provider, summary, url, status, checked_on)
                        values ('new-loan', 'loan', 'Theirs', 'P', 'S', 'https://www.example.com', 'open', '2026-12-01')""").update();
                request.completeAsync(() -> status(send(
                        set(
                                mode,
                                item(scheme("z-loan"), null),
                                item(scheme("new-loan"), null),
                                item(scheme("a-loan"), null)),
                        PERSON)));
                awaitBlocked(request);
            });

            assertThat(request).succeedsWithin(Duration.ofSeconds(10)).isEqualTo(expected);
            assertThat(read("new-loan").get("name").asString()).isEqualTo("Theirs");
        }
    }

    private ObjectNode scheme(String id) {
        return object("""
                {
                  "id": "%s", "type": "loan", "name": "New loan", "provider": "Example Lender", "summary": "A loan",
                  "url": "https://www.example.com/loan", "status": "open", "checkedOn": "2026-12-01",
                  "areas": {"regions": ["North East", "North West"]}, "sectors": ["construction"],
                  "interestRate": "6%%", "eligibility": ["First", "Second"]
                }""".formatted(id));
    }

    private ObjectNode item(JsonNode scheme, @Nullable Integer version) {
        var item = jsonMapper.createObjectNode();
        item.set("scheme", scheme.deepCopy());
        if (version != null) {
            item.put("version", version);
        }
        return item;
    }

    // As a client does once a person has confirmed what the check said.
    private List<ObjectNode> withVersions(List<ObjectNode> items, JsonNode check) {
        return IntStream.range(0, items.size())
                .mapToObj(position -> {
                    var item = items.get(position).deepCopy();
                    item.set("version", check.get("results").get(position).get("version"));
                    return item;
                })
                .toList();
    }

    private String set(String mode, ObjectNode... items) {
        return set(mode, List.of(items));
    }

    private String set(String mode, List<ObjectNode> items) {
        var set = jsonMapper.createObjectNode().put("mode", mode);
        set.putObject("origin").put("kind", "workbook").put("reference", WORKBOOK);
        set.putArray("changes").addAll(items);
        return set.toString();
    }

    private WebTestClient.ResponseSpec send(String set, @Nullable String person) {
        return send(set, person, token().roles(Roles.WRITE).sign());
    }

    private WebTestClient.ResponseSpec send(String set, @Nullable String person, String token) {
        return webTestClient
                .mutate()
                .responseTimeout(Duration.ofSeconds(30))
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(10_000_000))
                .build()
                .post()
                .uri("/v1/scheme-changes")
                .headers(headers -> {
                    headers.setBearerAuth(token);
                    if (person != null) {
                        headers.set("X-Changed-By", person);
                    }
                })
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(set)
                .exchange();
    }

    private static int status(WebTestClient.ResponseSpec response) {
        return response.expectBody().returnResult().getStatus().value();
    }

    private List<String> problems(WebTestClient.ResponseSpec response, int status, String title) {
        return json(expectProblem(response, status, title))
                .get("errors")
                .valueStream()
                .map(error -> error.get("pointer").asString() + " "
                        + error.get("code").asString())
                .toList();
    }

    private static List<String> outcomes(JsonNode result) {
        return result.get("results")
                .valueStream()
                .map(one -> one.get("id").asString() + " " + one.get("outcome").asString())
                .toList();
    }

    private void assertNothingSaved() {
        assertThat(count("schemes")).isEqualTo(11);
        assertThat(count("scheme_changes")).isZero();
        assertThat(read(HELD).get("name").asString()).isEqualTo("Example Growth Loan");
    }

    private ObjectNode read(String id) {
        return (ObjectNode) json(get("/v1/schemes/" + id));
    }

    private JsonNode json(WebTestClient.ResponseSpec response) {
        return json(response.expectStatus().isOk().expectBody());
    }

    private JsonNode json(WebTestClient.BodyContentSpec body) {
        return jsonMapper.readTree(body.returnResult().getResponseBody());
    }

    private ObjectNode object(String json) {
        return (ObjectNode) jsonMapper.readTree(json);
    }

    private long count(String table) {
        return jdbcClient.sql("select count(*) from " + table).query(Long.class).single();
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
