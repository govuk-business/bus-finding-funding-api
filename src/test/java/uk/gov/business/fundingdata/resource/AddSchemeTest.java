package uk.gov.business.fundingdata.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.secondKey;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.token;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.assertj.core.groups.Tuple;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.business.fundingdata.config.OpenApiConfiguration;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.integration.IntegrationTestBase;

@DisplayName("POST /v1/schemes")
class AddSchemeTest extends IntegrationTestBase {

    private static final String PERSON = "sam.jones@dsit.gov.uk";

    private static final String BY_HAND = "{\"kind\": \"entered-by-hand\"}";

    // Every published property a loan can have, with its lists in the order they are published. send() adds the
    // origin, which must be sent and is not published.
    private static final String LOAN = """
            {
              "id": "new-loan",
              "type": "loan",
              "name": "New Loan",
              "provider": "Example Lender",
              "summary": "Loans for “growing” businesses – from £25,000.",
              "whoCanApply": "Small businesses in the North West",
              "url": "https://www.example.com/new-loan",
              "applicationUrl": "https://www.example.com/new-loan/apply?from=list",
              "status": "open",
              "statusCheckedOn": "2026-12-02",
              "replacedBy": "example-growth-loan",
              "nextRound": "A second round is expected in spring",
              "checkedOn": "2026-12-01",
              "reviewBy": "2027-03-01",
              "areas": {"countries": ["Scotland", "Wales"], "regions": ["North West"], "localAuthorities": ["E07000008", "E08000003"]},
              "amount": {"min": 25000, "max": 2147483647},
              "sectors": ["construction", "manufacturing"],
              "purposes": ["grow-sales", "hire-staff"],
              "businessStages": ["established", "trading"],
              "legalStructures": ["limited-company", "partnership"],
              "spendTypes": ["capital", "revenue"],
              "closesOn": "2027-06-30",
              "supportSpeed": "1-to-3-months",
              "decisionTime": "About 6 weeks",
              "matchFundingRequired": true,
              "matchFundingPercent": 0,
              "premisesRequired": false,
              "premisesTenure": "either",
              "interestRate": "From 6% a year",
              "repaymentTerm": "1 to 5 years",
              "fees": "No arrangement fee",
              "eligibility": ["Trading for 12 months", "Based in the United Kingdom", "An active bank account"]
            }""";

    private static final String SMALLEST = """
            {
              "id": "new-grant",
              "type": "grant",
              "name": "New Grant",
              "provider": "Example Council",
              "summary": "Grants for new equipment.",
              "url": "https://www.example.com/new-grant",
              "status": "open",
              "checkedOn": "2026-12-01",
              "eligibility": ["Based in the United Kingdom"]
            }""";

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
                    .uri("/v1/schemes")
                    .header("X-Changed-By", PERSON)
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(LOAN)
                    .exchange();

            expectProblem(response, 401, "Token required");
            assertNothingSaved();
        }

        @Test
        void tokenWithOnlyTheReadRoleIsRefusedBeforeTheRequestIsRead() {
            for (var body : List.of(LOAN, "{}", "not JSON")) {
                expectProblem(send(body, token().roles(Roles.READ).sign(), PERSON), 403, "Not allowed");
            }
            assertNothingSaved();
        }

        @Test
        void writeRoleFromKeyThatCannotCarryItIsRefused() {
            var token = token().roles(Roles.WRITE).signedWith(secondKey()).sign();

            expectProblem(send(LOAN, token, PERSON), 401, "Token not recognised");
            assertNothingSaved();
        }

        // Each change is recorded with the client and the token that made it, so both are needed.
        @Test
        void tokenThatCanWriteButDoesNotSayWhoseItIsIsRefused() {
            var tokens = List.of(
                    token().roles(Roles.WRITE).client(null).sign(),
                    token().roles(Roles.WRITE).client(" ").sign(),
                    token().roles(Roles.WRITE).identifier(null).sign());
            for (var token : tokens) {
                expectProblem(send(LOAN, token, PERSON), 401, "Token not recognised");
            }
            assertNothingSaved();
        }
    }

    @Nested
    @DisplayName("validates requests")
    class Validation {

        @Test
        void personIsNeeded() {
            var notPeople = new ArrayList<@Nullable String>(List.of(
                    "",
                    "Sam Jones",
                    "sam.jones",
                    "@dsit.gov.uk",
                    "sam@dsit",
                    "a b@dsit.gov.uk",
                    "sam@dsit..uk",
                    "sam@.gov.uk",
                    "sam@dsit.gov.uk."));
            notPeople.add("a".repeat(250) + "@dsit.gov.uk");
            notPeople.add(null);
            for (var person : notPeople) {
                expectProblem(send(LOAN, writeToken(), person), 400, "Person not given")
                        .jsonPath("detail")
                        .isEqualTo("Send the signed-in person's work email address in the X-Changed-By header")
                        .jsonPath("errors")
                        .doesNotExist();
            }
            assertNothingSaved();
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "not JSON", "{\"id\": ", "{\"id\": \"a\",}"})
        void bodyThatIsNotJsonIsRefused(String body) {
            expectProblem(send(body), 400, "Bad request");
            assertNothingSaved();
        }

        @ParameterizedTest
        @ValueSource(strings = {"[]", "\"text\"", "42", "null"})
        void bodyThatIsNotOneSchemeIsRefused(String body) {
            send(body).expectStatus().isBadRequest();
            assertNothingSaved();
        }

        @Test
        void bodyThatIsNotSentAsJsonIsRefused() {
            var response = webTestClient
                    .post()
                    .uri("/v1/schemes")
                    .headers(headers -> headers.setBearerAuth(writeToken()))
                    .header("X-Changed-By", PERSON)
                    .contentType(MediaType.TEXT_PLAIN)
                    .bodyValue(LOAN)
                    .exchange();

            expectProblem(response, 415, "Unsupported media type");
            assertNothingSaved();
        }

        static Stream<Arguments> wrongValues() {
            return Stream.of(
                    wrong("id", "\"New Loan\"", "/id", "pattern"),
                    wrong("id", "\"new--loan\"", "/id", "pattern"),
                    wrong("id", "\"new-loan\\n\"", "/id", "pattern"),
                    wrong("id", "\"" + "a".repeat(101) + "\"", "/id", "pattern"),
                    wrong("id", "null", "/id", "required"),
                    wrong("type", "\"mortgage\"", "/type", "not-on-list"),
                    wrong("type", "\"Loan\"", "/type", "not-on-list"),
                    wrong("name", "\"\"", "/name", "empty"),
                    wrong("name", "\" \\t\"", "/name", "empty"),
                    wrong("name", "42", "/name", "wrong-type"),
                    // It cannot be held in the database
                    wrong("name", "\"New\\u0000Loan\"", "/name", "pattern"),
                    wrong("url", "\"http://www.example.com\"", "/url", "https-only"),
                    wrong("url", "\"https://www.example.com/a b\"", "/url", "https-only"),
                    wrong("url", "\"https://www.example.com/a\\u00a0b\"", "/url", "https-only"),
                    wrong("url", "\"https://www.example.com\\n\"", "/url", "https-only"),
                    wrong("url", "\"https://\"", "/url", "https-only"),
                    // No site is named
                    wrong("url", "\"https:///apply\"", "/url", "https-only"),
                    wrong("url", "\"https://#apply\"", "/url", "https-only"),
                    wrong("url", "\"https://localhost/apply\"", "/url", "https-only"),
                    wrong("applicationUrl", "\"https://?from=list\"", "/applicationUrl", "https-only"),
                    wrong("applicationUrl", "\"www.example.com\"", "/applicationUrl", "https-only"),
                    wrong("status", "\"closed\"", "/status", "not-on-list"),
                    wrong("replacedBy", "\"no-such-scheme\"", "/replacedBy", "unknown-scheme"),
                    wrong("replacedBy", "\"new-loan\"", "/replacedBy", "unknown-scheme"),
                    wrong("checkedOn", "\"1 December 2026\"", "/checkedOn", "wrong-type"),
                    wrong("checkedOn", "\"2026-02-30\"", "/checkedOn", "wrong-type"),
                    wrong("checkedOn", "\"2026-12-01T10:00:00Z\"", "/checkedOn", "wrong-type"),
                    // Java has a year 0 and the database does not
                    wrong("checkedOn", "\"0000-01-01\"", "/checkedOn", "wrong-type"),
                    wrong("closesOn", "\"0000-12-31\"", "/closesOn", "wrong-type"),
                    wrong("reviewBy", "\"2026-11-30\"", "/reviewBy", "date-order"),
                    wrong("areas", "[\"Wales\"]", "/areas", "wrong-type"),
                    wrong("areas", "{\"countries\": [\"France\"]}", "/areas/countries/0", "not-on-list"),
                    // A region is not a country, and a country is given by name and not by code
                    wrong("areas", "{\"countries\": [\"Wales\", \"North West\"]}", "/areas/countries/1", "not-on-list"),
                    wrong("areas", "{\"countries\": [\"W92000004\"]}", "/areas/countries/0", "not-on-list"),
                    // A county is sent as the districts in it
                    wrong(
                            "areas",
                            "{\"localAuthorities\": [\"E10000003\"]}",
                            "/areas/localAuthorities/0",
                            "not-on-list"),
                    // So is a combined authority
                    wrong(
                            "areas",
                            "{\"localAuthorities\": [\"E47000002\"]}",
                            "/areas/localAuthorities/0",
                            "not-on-list"),
                    wrong("areas", "{\"towns\": [\"Leeds\"]}", "/areas/towns", "unknown-property"),
                    wrong("amount", "5000", "/amount", "wrong-type"),
                    wrong("amount", "{\"min\": 2, \"max\": 1}", "/amount/min", "min-above-max"),
                    wrong("amount", "{\"min\": -1}", "/amount/min", "out-of-range"),
                    wrong("amount", "{\"max\": 2147483648}", "/amount/max", "out-of-range"),
                    wrong("amount", "{\"max\": 99999999999999999999999}", "/amount/max", "out-of-range"),
                    wrong("amount", "{\"max\": 10.5}", "/amount/max", "wrong-type"),
                    wrong("amount", "{\"max\": \"5000\"}", "/amount/max", "wrong-type"),
                    wrong("amount", "{\"minimum\": 5}", "/amount/minimum", "unknown-property"),
                    wrong("sectors", "\"construction\"", "/sectors", "wrong-type"),
                    wrong("sectors", "[\"construction\", \"magic\"]", "/sectors/1", "not-on-list"),
                    wrong("sectors", "[\"construction\", \"construction\"]", "/sectors/1", "duplicate"),
                    wrong("sectors", "[null]", "/sectors/0", "wrong-type"),
                    wrong("purposes", "[\"magic\"]", "/purposes/0", "not-on-list"),
                    wrong("businessStages", "[\"magic\"]", "/businessStages/0", "not-on-list"),
                    wrong("legalStructures", "[\"magic\"]", "/legalStructures/0", "not-on-list"),
                    wrong("spendTypes", "[\"magic\"]", "/spendTypes/0", "not-on-list"),
                    wrong("supportSpeed", "\"soon\"", "/supportSpeed", "not-on-list"),
                    wrong("matchFundingRequired", "\"yes\"", "/matchFundingRequired", "wrong-type"),
                    wrong("matchFundingPercent", "101", "/matchFundingPercent", "out-of-range"),
                    wrong("premisesTenure", "\"lease\"", "/premisesTenure", "not-on-list"),
                    wrong("contribution", "\"Half\"", "/contribution", "only-for-type"),
                    wrong("paidInArrears", "false", "/paidInArrears", "only-for-type"),
                    wrong("investmentType", "\"Venture capital\"", "/investmentType", "only-for-type"),
                    wrong("eligibility", "[]", "/eligibility", "required"),
                    wrong("eligibility", "null", "/eligibility", "required"),
                    wrong("eligibility", "[\"One\", \"\"]", "/eligibility/1", "empty"),
                    wrong("eligibility", statements(101), "/eligibility", "too-many"),
                    wrong("sourceType", "\"magic\"", "/sourceType", "not-on-list"),
                    wrong("checkedBy", "\"\"", "/checkedBy", "empty"),
                    wrong("origin", "null", "/origin", "required"),
                    wrong("origin", "\"workbook\"", "/origin", "wrong-type"),
                    wrong("origin", "{}", "/origin/kind", "required"),
                    wrong("origin", "{\"kind\": \"magic\", \"reference\": \"a\"}", "/origin/kind", "not-on-list"),
                    wrong("origin", "{\"kind\": \"workbook\"}", "/origin/reference", "required"),
                    wrong("origin", "{\"kind\": \"validator\", \"reference\": \" \"}", "/origin/reference", "empty"),
                    wrong(
                            "origin",
                            "{\"kind\": \"workbook\", \"reference\": \"" + "a".repeat(501) + "\"}",
                            "/origin/reference",
                            "pattern"),
                    wrong(
                            "origin",
                            "{\"kind\": \"entered-by-hand\", \"reference\": \"a\"}",
                            "/origin/reference",
                            "only-for-type"),
                    wrong(
                            "origin",
                            "{\"kind\": \"workbook\", \"reference\": \"one-platform-workbook\\u00a0\"}",
                            "/origin/reference",
                            "pattern"),
                    wrong(
                            "origin",
                            "{\"kind\": \"workbook\", \"reference\": \"\\u2007one-platform-workbook\"}",
                            "/origin/reference",
                            "pattern"),
                    wrong(
                            "origin",
                            "{\"kind\": \"workbook\", \"reference\": \"one-platform-workbook \"}",
                            "/origin/reference",
                            "pattern"),
                    wrong(
                            "origin",
                            "{\"kind\": \"entered-by-hand\", \"page\": \"a\"}",
                            "/origin/page",
                            "unknown-property"),
                    wrong("whoCanAply", "\"Anyone\"", "/whoCanAply", "unknown-property"),
                    wrong("a/b~c", "null", "/a~1b~0c", "unknown-property"));
        }

        private static String statements(int howMany) {
            return IntStream.rangeClosed(1, howMany)
                    .mapToObj(number -> "\"Statement " + number + "\"")
                    .collect(Collectors.joining(",", "[", "]"));
        }

        private static Arguments wrong(String property, String value, String pointer, String code) {
            return Arguments.of(property, value, pointer, code);
        }

        // What the specification says, and not what the code holds, so that a service relying on it is not misled. Each
        // scheme has an empty name as well, so that none is saved and a detail that is allowed shows no problem.
        @Test
        void eachTypeRefusesExactlyTheDetailsTheSpecificationMarksForAnother() {
            var specification = jsonMapper.readTree(webTestClient
                    .get()
                    .uri("/openapi.json")
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String.class)
                    .returnResult()
                    .getResponseBody());
            var properties = specification.at("/components/schemas/Scheme/properties");
            var marked = 0;
            for (JsonNode type : specification.at("/components/schemas/Scheme/properties/type/enum")) {
                for (Map.Entry<String, JsonNode> property : properties.properties()) {
                    JsonNode forType = property.getValue().get(OpenApiConfiguration.FOR_TYPE);
                    if (forType == null) {
                        continue;
                    }
                    marked++;
                    var scheme = (ObjectNode) jsonMapper.readTree(SMALLEST);
                    scheme.put("type", type.asString()).put("name", "");
                    if (property.getValue().path("type").toString().contains("\"boolean\"")) {
                        scheme.put(property.getKey(), true);
                    } else {
                        scheme.put(property.getKey(), "Some");
                    }
                    var expected = new ArrayList<Tuple>(List.of(tuple("/name", "empty")));
                    if (!forType.asString().equals(type.asString())) {
                        expected.add(tuple("/" + property.getKey(), "only-for-type"));
                    }

                    assertThat(errors(send(scheme.toString())))
                            .describedAs(property.getKey() + " on a " + type.asString())
                            .extracting(Error::pointer, Error::code)
                            .containsExactlyInAnyOrderElementsOf(expected);
                }
            }
            assertThat(marked).isEqualTo(27);
            assertNothingSaved();
        }

        // The rest of the scheme is right, so this also checks that one problem is reported as one.
        @ParameterizedTest(name = "{0}: {1} is {3}")
        @MethodSource("wrongValues")
        void wrongValueIsReportedWithWhereItIs(String property, String value, String pointer, String code) {
            var errors = errors(send(loanWith(property, value)));

            assertThat(errors).extracting(Error::pointer, Error::code).containsExactly(tuple(pointer, code));
            assertThat(errors.getFirst().detail()).isNotBlank();
            assertNothingSaved();
        }

        // Half of a pair of codes that together make one character. It cannot be held in the database. Sent as it is
        // written here, because reading it as JSON first would change it.
        @Test
        void halfCharacterIsRefused() {
            assertThat(errors(send(SMALLEST.replace("New Grant", "New \\ud83d Grant"))))
                    .extracting(Error::pointer, Error::code)
                    .containsExactly(tuple("/name", "pattern"));
            assertNothingSaved();
        }

        @Test
        void everythingThatIsMissingIsReportedAtOnce() {
            assertThat(errors(send("{}")))
                    .extracting(Error::pointer, Error::code)
                    .containsExactlyInAnyOrder(Stream.of(
                                    "id",
                                    "type",
                                    "name",
                                    "provider",
                                    "summary",
                                    "url",
                                    "status",
                                    "checkedOn",
                                    "eligibility",
                                    "origin")
                            .map(name -> tuple("/" + name, "required"))
                            .toArray(Tuple[]::new));
        }

        @Test
        void severalProblemsAreReportedInOneResponseAndNothingIsSaved() {
            var scheme = object(LOAN);
            scheme.put("type", "grant");
            scheme.put("url", "http://www.example.com");
            scheme.put("reviewBy", "2026-01-01");
            scheme.putObject("amount").put("min", 10).put("max", 5);

            var response = expectProblem(send(scheme.toString()), 400, "The scheme has problems")
                    .jsonPath("detail")
                    .isEqualTo("6 problems. Nothing was saved")
                    .returnResult();
            assertThat(errorsIn(response.getResponseBody()))
                    .extracting(Error::pointer)
                    .containsExactlyInAnyOrder(
                            "/url", "/reviewBy", "/amount/min", "/interestRate", "/repaymentTerm", "/fees");
            assertNothingSaved();
        }

        @Test
        void identifierThatIsAlreadyUsedIsRefusedAndTheSchemeThatHasItIsUnchanged() {
            var before = published("example-growth-loan");

            expectProblem(
                            send(loanWith("id", "\"example-growth-loan\"")
                                    .replace("\"replacedBy\":\"example-growth-loan\",", "")),
                            409,
                            "Scheme already exists")
                    .jsonPath("detail")
                    .isEqualTo("There is already a scheme with the identifier example-growth-loan. Nothing was saved");

            assertThat(published("example-growth-loan")).isEqualTo(before);
            assertNothingSaved();
        }

        // A copy removes a scheme that is not in its source, and keeps its history.
        @Test
        void identifierOfSchemeThatIsNoLongerHeldIsRefusedAndItsHistoryIsUnchanged() {
            send(LOAN).expectStatus().isCreated();
            jdbcClient.sql("delete from schemes where id = 'new-loan'").update();
            var before = changes();
            assertThat(before).hasSize(1);

            expectProblem(send(LOAN), 409, "Identifier already used")
                    .jsonPath("detail")
                    .isEqualTo("The identifier new-loan was used by a scheme that is no longer held. "
                            + "Use a different one. Nothing was saved");

            assertThat(changes()).isEqualTo(before);
            get("/v1/schemes/new-loan").expectStatus().isNotFound();
        }

        // The other request has saved its scheme but not finished, so this one cannot see it when it looks. The
        // database then makes this one wait, and refuses it when the other finishes.
        @Test
        void identifierTakenByAnotherRequestAtTheSameMomentIsRefused() throws Exception {
            var answer = transactionTemplate.execute(_ -> {
                jdbcClient
                        .sql("insert into schemes (id, type, name, provider, summary, url, checked_on) values "
                                + "('new-loan', 'loan', 'Other', 'Other', 'Other', 'https://www.example.com', now())")
                        .update();
                var request = CompletableFuture.supplyAsync(() -> send(LOAN));
                awaitBlockedInsert(request);
                return request;
            });

            expectProblem(answer.get(10, TimeUnit.SECONDS), 409, "Scheme already exists");
            assertThat(published("new-loan").get("name").asString()).isEqualTo("Other");
            assertThat(changes()).isEmpty();
        }

        // A copy holds this lock while it works. The request cannot see what the copy has done when it looks, and has
        // to wait to save its scheme.
        @Test
        void identifierOfSchemeThatCopyRemovesAtTheSameMomentIsRefused() throws Exception {
            var answer = transactionTemplate.execute(_ -> {
                jdbcClient.sql("lock table schemes in exclusive mode").update();
                jdbcClient
                        .sql(
                                "insert into scheme_changes (scheme_id, change, scheme) values ('new-loan', 'loaded', '{}')")
                        .update();
                var request = CompletableFuture.supplyAsync(() -> send(LOAN));
                awaitBlockedInsert(request);
                return request;
            });

            expectProblem(answer.get(10, TimeUnit.SECONDS), 409, "Identifier already used");
            get("/v1/schemes/new-loan").expectStatus().isNotFound();
            assertThat(changes()).hasSize(1);
        }

        @Test
        void eachProblemInListIsReportedAtThePositionItWasSentIn() {
            var scheme =
                    loanWith("sectors", "[\"magic\", \"construction\", 7, \"magic\", \"construction\", \"spells\"]");

            assertThat(errors(send(scheme)))
                    .extracting(Error::pointer, Error::code)
                    .containsExactlyInAnyOrder(
                            tuple("/sectors/0", "not-on-list"),
                            tuple("/sectors/2", "wrong-type"),
                            tuple("/sectors/3", "duplicate"),
                            tuple("/sectors/4", "duplicate"),
                            tuple("/sectors/5", "not-on-list"));
            assertNothingSaved();
        }

        // The scheme has been written by the time its record is refused, so this shows that it is taken back out.
        @Test
        void schemeIsNotSavedIfTheChangeCannotBeRecorded() {
            var token = token().roles(Roles.WRITE).identifier("refused-by-test").sign();
            jdbcClient
                    .sql(
                            "alter table scheme_changes add constraint refused_by_test check (token_id <> 'refused-by-test')")
                    .update();
            try {
                send(LOAN, token, PERSON).expectStatus().isEqualTo(500);
            } finally {
                jdbcClient
                        .sql("alter table scheme_changes drop constraint refused_by_test")
                        .update();
            }

            assertNothingSaved();
            var tables = jdbcClient
                    .sql("select table_name from information_schema.columns "
                            + "where column_name = 'scheme_id' and table_schema = current_schema()")
                    .query(String.class)
                    .list();
            assertThat(tables).contains("loan_details", "scheme_eligibility", "scheme_changes");
            for (var table : tables) {
                assertThat(jdbcClient
                                .sql("select count(*) from " + table + " where scheme_id = 'new-loan'")
                                .query(Long.class)
                                .single())
                        .as(table)
                        .isZero();
            }
            // Nothing is in the way of sending it again
            send(LOAN, token, PERSON).expectStatus().isCreated();
        }

        // Fails when a property is added to the published format and not to the checks.
        @Test
        void everyPublishedPropertyIsRecognised() {
            var scheme = jsonMapper.createObjectNode();
            Stream.of(Scheme.class.getRecordComponents())
                    .map(RecordComponent::getName)
                    .forEach(name -> scheme.put(name, 1.5));

            assertThat(errors(send(scheme.toString())))
                    // All but the day its page was last found unchanged, which is ignored here whatever it is
                    .hasSize(Scheme.class.getRecordComponents().length - 1)
                    .extracting(Error::code)
                    .containsOnly("wrong-type");
        }
    }

    @Nested
    @DisplayName("works")
    class HappyPath {

        @Test
        void schemeIsReadBackExactlyAsItWasSent() {
            send(LOAN)
                    .expectStatus()
                    .isCreated()
                    .expectHeader()
                    .valueEquals("Location", "/v1/schemes/new-loan")
                    .expectHeader()
                    .valueEquals("ETag", "\"1\"")
                    .expectHeader()
                    .valueEquals("Cache-Control", "no-store")
                    .expectHeader()
                    .contentType(MediaType.APPLICATION_JSON)
                    .expectBody()
                    .json(LOAN, JsonCompareMode.STRICT);

            get("/v1/schemes/new-loan").expectStatus().isOk().expectBody().json(LOAN, JsonCompareMode.STRICT);
            assertThat(listed("new-loan")).isEqualTo(object(LOAN));
        }

        @Test
        void schemeWithOnlyWhatIsRequiredIsReadBackExactlyAsItWasSent() {
            send(SMALLEST).expectStatus().isCreated().expectBody().json(SMALLEST, JsonCompareMode.STRICT);

            assertThat(published("new-grant")).isEqualTo(object(SMALLEST));
        }

        @Test
        void detailsOfEachTypeAreKept() {
            var grant = object(SMALLEST);
            grant.put("contribution", "70% of the cost");
            grant.put("paidInArrears", true);
            grant.put("subsidyControlApplies", false);
            var equity = object(SMALLEST);
            equity.put("id", "new-equity");
            equity.put("type", "equity");
            equity.put("investmentType", "Venture capital");
            equity.put("ownershipExchangeRequired", true);
            equity.put("followOnInvestmentAvailable", false);

            for (var scheme : List.of(grant, equity)) {
                send(scheme.toString()).expectStatus().isCreated();
                assertThat(published(scheme.get("id").asString())).isEqualTo(scheme);
            }
        }

        // A scheme that was read from the API can be sent back.
        @Test
        void everyExampleSchemeCanBeSentBackUnderNewIdentifier() {
            var schemes =
                    jsonMapper.readTree(resource("/expected/schemes.json")).get("schemes");
            assertThat(schemes.size()).isPositive();

            for (var example : schemes) {
                var scheme = ((ObjectNode) example.deepCopy())
                        .put("id", example.get("id").asString() + "-copy");

                send(scheme.toString()).expectStatus().isCreated();
                assertThat(published(scheme.get("id").asString())).isEqualTo(scheme);
            }
        }

        @Test
        void nullAndEmptyMeanTheSameAsLeavingPropertyOut() {
            var scheme = object(SMALLEST);
            scheme.putNull("whoCanApply");
            scheme.putNull("areas");
            scheme.putNull("interestRate");
            scheme.putNull("sourceType");
            scheme.putObject("amount");
            scheme.putArray("sectors");

            send(scheme.toString()).expectStatus().isCreated().expectBody().json(SMALLEST, JsonCompareMode.STRICT);
        }

        @Test
        void emptyAreasMeanTheWholeOfTheUnitedKingdom() {
            var scheme = object(SMALLEST);
            scheme.putObject("areas").putArray("countries");

            send(scheme.toString()).expectStatus().isCreated().expectBody().json(SMALLEST, JsonCompareMode.STRICT);
        }

        @Test
        void furthestDatesAndLongestEligibilityAreReadBackAsSent() {
            var scheme = object(SMALLEST);
            scheme.put("checkedOn", "0001-01-01");
            scheme.put("reviewBy", "9999-12-31");
            var eligibility = scheme.putArray("eligibility");
            IntStream.rangeClosed(1, 100).forEach(number -> eligibility.add("Statement " + number));

            send(scheme.toString()).expectStatus().isCreated();
            assertThat(published("new-grant")).isEqualTo(scheme);
        }

        @Test
        void listsArePublishedInOrderAndEligibilityAsItWasSent() {
            var scheme = object(SMALLEST);
            scheme.putArray("sectors").add("manufacturing").add("construction");
            scheme.putArray("eligibility").add("Second in the alphabet").add("First in the alphabet");

            send(scheme.toString())
                    .expectStatus()
                    .isCreated()
                    .expectBody()
                    .jsonPath("sectors")
                    .isEqualTo(List.of("construction", "manufacturing"))
                    .jsonPath("eligibility")
                    .isEqualTo(List.of("Second in the alphabet", "First in the alphabet"));
        }

        @Test
        void whatIsHeldButNotPublishedIsSavedAndNotShown() {
            var scheme = object(SMALLEST);
            scheme.put("sourceType", "council-signpost");
            scheme.put("checkedBy", "Example checker");

            send(scheme.toString()).expectStatus().isCreated().expectBody().json(SMALLEST, JsonCompareMode.STRICT);

            assertThat(jdbcClient
                            .sql("select source_type, checked_by, example from schemes where id = 'new-grant'")
                            .query()
                            .singleRow())
                    .isEqualTo(Map.of(
                            "source_type", "council-signpost", "checked_by", "Example checker", "example", false));
        }

        @Test
        void eachKindOfOriginIsSavedAndNotShown() {
            // 500 characters, each of which Java counts as two
            var longest = "😀".repeat(500);
            for (var origin : List.of(
                    "{\"kind\": \"workbook\", \"reference\": \"one-platform-workbook\"}",
                    "{\"kind\": \"validator\", \"reference\": \"https://www.example.com/a page\"}",
                    "{\"kind\": \"validator\", \"reference\": \"" + longest + "\"}",
                    "{\"kind\": \"entered-by-hand\", \"reference\": null}",
                    BY_HAND)) {
                var scheme = object(SMALLEST);
                var sent = object(origin);
                scheme.set("origin", sent);

                send(scheme.toString()).expectStatus().isCreated().expectBody().json(SMALLEST, JsonCompareMode.STRICT);

                assertThat(published("new-grant")).isEqualTo(object(SMALLEST));
                var held = jdbcClient
                        .sql("select origin_kind, origin_reference from schemes where id = 'new-grant'")
                        .query()
                        .singleRow();
                assertThat(held).containsEntry("origin_kind", sent.get("kind").asString());
                assertThat(held)
                        .containsEntry(
                                "origin_reference",
                                sent.hasNonNull("reference")
                                        ? sent.get("reference").asString()
                                        : null);
                jdbcClient.sql("delete from schemes where id = 'new-grant'").update();
                jdbcClient
                        .sql("delete from scheme_changes where scheme_id = 'new-grant'")
                        .update();
            }
        }

        @Test
        void whoAddedTheSchemeIsRecordedWithTheSchemeAsPublished() {
            var token = token().roles(Roles.WRITE)
                    .client("funding-admin")
                    .identifier("token-1")
                    .sign();
            var scheme = object(SMALLEST).put("checkedBy", "Example checker");

            send(scheme.toString(), token, PERSON).expectStatus().isCreated();

            assertThat(changes()).hasSize(1);
            var change = changes().getFirst();
            assertThat(change)
                    .containsEntry("scheme_id", "new-grant")
                    .containsEntry("change", "added")
                    .containsEntry("service", "funding-admin")
                    .containsEntry("token_id", "token-1")
                    .containsEntry("person", PERSON)
                    .containsEntry("checked_by", "Example checker")
                    .containsEntry("source_type", null);
            assertThat(object(String.valueOf(change.get("scheme")))).isEqualTo(object(SMALLEST));
        }
    }

    private record Error(@Nullable String pointer, String code, String detail) {}

    private static Tuple tuple(String pointer, String code) {
        return Tuple.tuple(pointer, code);
    }

    private static String writeToken() {
        return token().roles(Roles.WRITE).sign();
    }

    private WebTestClient.ResponseSpec send(String body) {
        return send(body, writeToken(), PERSON);
    }

    private WebTestClient.ResponseSpec send(String body, String token, @Nullable String person) {
        Consumer<HttpHeaders> headers = sent -> {
            sent.setBearerAuth(token);
            if (person != null) {
                sent.set("X-Changed-By", person);
            }
        };
        return webTestClient
                .post()
                .uri("/v1/schemes")
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(withOrigin(body))
                .exchange();
    }

    // Adds an origin, unless the test sends one itself or sends something that is not a scheme. The rest is sent
    // exactly as it was written, because some tests send text that cannot be read.
    private static String withOrigin(String body) {
        if (!body.startsWith("{") || body.equals("{}") || body.contains("\"origin\"")) {
            return body;
        }
        return "{\"origin\": " + BY_HAND + "," + body.substring(1);
    }

    private List<Error> errors(WebTestClient.ResponseSpec response) {
        return errorsIn(expectProblem(response, 400, "The scheme has problems")
                .returnResult()
                .getResponseBody());
    }

    private List<Error> errorsIn(byte @Nullable [] body) {
        return jsonMapper
                .readTree(body)
                .get("errors")
                .valueStream()
                .map(error -> jsonMapper.treeToValue(error, Error.class))
                .toList();
    }

    private ObjectNode object(String json) {
        return (ObjectNode) jsonMapper.readTree(json);
    }

    private String loanWith(String property, String value) {
        var scheme = object(LOAN);
        scheme.set(property, jsonMapper.readTree(value));
        return scheme.toString();
    }

    private JsonNode published(String id) {
        return jsonMapper.readTree(get("/v1/schemes/" + id)
                .expectStatus()
                .isOk()
                .expectBody()
                .returnResult()
                .getResponseBody());
    }

    private JsonNode listed(String id) {
        return jsonMapper
                .readTree(get("/v1/schemes")
                        .expectStatus()
                        .isOk()
                        .expectBody()
                        .returnResult()
                        .getResponseBody())
                .get("schemes")
                .valueStream()
                .filter(scheme -> scheme.get("id").asString().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private List<Map<String, Object>> changes() {
        return jdbcClient
                .sql("select *, scheme::text as scheme from scheme_changes order by id")
                .query()
                .listOfRows();
    }

    // Only the example schemes are there, as before each test, and no change has been recorded.
    private void assertNothingSaved() {
        assertThat(jdbcClient
                        .sql("select count(*) from schemes where not example")
                        .query(Long.class)
                        .single())
                .isZero();
        assertThat(changes()).isEmpty();
    }

    // Waits until the request is held up by the database, which shows that it got past its own check.
    private void awaitBlockedInsert(CompletableFuture<?> request) {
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
