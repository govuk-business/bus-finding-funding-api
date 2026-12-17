package uk.gov.business.fundingdata.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.token;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.integration.IntegrationTestBase;

/**
 * With {@code RECORD_WHO_MADE_CHANGES} off, as on Heroku: no change needs a person, and neither the person nor the
 * name of whoever checked a scheme is kept or logged, even when a client sends them. The other tests run with it on.
 */
@DisplayName("with RECORD_WHO_MADE_CHANGES off")
@TestPropertySource(properties = "funding-data.record-who-made-changes=false")
@ExtendWith(OutputCaptureExtension.class)
class NotRecordingWhoMadeChangesTest extends IntegrationTestBase {

    private static final String PERSON = "sam.jones@dsit.gov.uk";
    private static final String CHECKER = "Sam Jones";

    private static final String LOAN = """
            {
              "id": "new-loan", "type": "loan", "name": "New Loan", "provider": "Example Lender",
              "summary": "A loan", "url": "https://www.example.com/new-loan", "status": "open",
              "checkedOn": "2026-12-01", "eligibility": ["Based in the United Kingdom"]
            }""";

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void schemeCanBeAddedChangedAndClosedWithoutAPerson() {
        var loan = object(LOAN);
        add(withOrigin(loan), null).expectStatus().isCreated();

        loan.put("name", "Renamed Loan");
        change(loan, "\"1\"", null).expectStatus().isOk();

        loan.put("status", "closed-permanent");
        change(loan, "\"2\"", null).expectStatus().isOk();

        assertThat(changes())
                .extracting(row -> row.get("change"), row -> row.get("service"), row -> row.get("person"))
                .containsExactly(
                        tuple("added", "find-funding", null),
                        tuple("changed", "find-funding", null),
                        tuple("closed", "find-funding", null));
    }

    @Test
    void personAndCheckerThatAreSentAreNeitherKeptNorLogged(CapturedOutput output) {
        var loan = object(LOAN).put("checkedBy", CHECKER);
        add(withOrigin(loan), PERSON).expectStatus().isCreated();

        loan.put("name", "Renamed Loan");
        change(loan, "\"1\"", PERSON).expectStatus().isOk();

        var set = jsonMapper.createObjectNode().put("mode", "save");
        set.putObject("origin").put("kind", "workbook").put("reference", "one-platform-workbook");
        set.putArray("changes")
                .addObject()
                .set("scheme", object(LOAN).put("id", "set-loan").put("checkedBy", CHECKER));
        sendSet(set.toString(), PERSON).expectStatus().isOk();

        assertThat(changes()).hasSize(3).allSatisfy(row -> {
            assertThat(row.get("person")).isNull();
            assertThat(row.get("checked_by")).isNull();
        });
        assertThat(jdbcClient
                        .sql(
                                "select count(*) from schemes where checked_by is not null and id in ('new-loan', 'set-loan')")
                        .query(Long.class)
                        .single())
                .isZero();
        var history = json(webTestClient
                .get()
                .uri("/v1/schemes/new-loan/history")
                .headers(setAuthorisation(Roles.WRITE))
                .exchange());
        assertThat(history.toString()).doesNotContain(PERSON).doesNotContain(CHECKER);
        assertThat(output.getAll()).doesNotContain(PERSON).doesNotContain(CHECKER);
    }

    // A name held from before the setting was turned off goes with the next change.
    @Test
    void checkerHeldFromBeforeIsRemovedByTheNextChange() {
        var loan = object(LOAN);
        add(withOrigin(loan), null).expectStatus().isCreated();
        jdbcClient
                .sql("update schemes set checked_by = 'Sam Jones' where id = 'new-loan'")
                .update();

        loan.put("name", "Renamed Loan");
        change(loan, "\"1\"", null).expectStatus().isOk();

        assertThat(checkedBy("new-loan")).isEmpty();
    }

    @Test
    void unchangedSchemeSentBackWithACheckerIsNotAChange() {
        var loan = object(LOAN);
        sendSet(set("save", loan, null), null).expectStatus().isOk();
        loan.put("checkedBy", CHECKER);

        change(loan, "\"1\"", null).expectStatus().isOk();
        var item = set("check-only", loan, 1);
        assertThat(json(sendSet(item, null)).at("/results/0/outcome").asString())
                .isEqualTo("unchanged");
        sendSet(set("save", loan, 1), null).expectStatus().isOk();

        get("/v1/schemes/new-loan").expectHeader().valueEquals("ETag", "\"1\"");
        assertThat(changes()).hasSize(1);
    }

    @Test
    void changeSetThatChangesASchemeDoesNotKeepItsChecker() {
        var loan = object(LOAN);
        sendSet(set("save", loan, null), null).expectStatus().isOk();
        loan.put("name", "Renamed Loan").put("checkedBy", CHECKER);

        var check = json(sendSet(set("check-only", loan, 1), null));
        assertThat(check.at("/results/0/changedProperties").toString()).isEqualTo("[\"name\"]");
        sendSet(set("save", loan, 1), null).expectStatus().isOk();

        assertThat(changes())
                .hasSize(2)
                .allSatisfy(row -> assertThat(row.get("checked_by")).isNull());
        assertThat(checkedBy("new-loan")).isEmpty();
    }

    // A name held from before the setting was turned off goes with the scheme's next change, even when nothing else
    // changes. That is one new version, which says only that the name was removed.
    @Test
    void checkerHeldFromBeforeIsRemovedEvenWhenNothingElseChanges() {
        var loan = object(LOAN);
        sendSet(set("save", loan, null), null).expectStatus().isOk();
        jdbcClient
                .sql("update schemes set checked_by = 'Sam Jones' where id = 'new-loan'")
                .update();

        var check = json(sendSet(set("check-only", loan, 1), null));
        assertThat(check.at("/results/0/outcome").asString()).isEqualTo("changed");
        assertThat(check.at("/results/0/changedProperties").toString()).isEqualTo("[\"checkedBy\"]");
        sendSet(set("save", loan, 1), null).expectStatus().isOk();
        sendSet(set("save", loan, 2), null).expectStatus().isOk();

        assertThat(checkedBy("new-loan")).isEmpty();
        assertThat(changes()).extracting(row -> row.get("change")).containsExactly("added", "changed");
    }

    @Test
    void checkOnlySetNeedsNoPerson() {
        var set = jsonMapper.createObjectNode().put("mode", "check-only");
        set.putObject("origin").put("kind", "workbook").put("reference", "one-platform-workbook");
        set.putArray("changes").addObject().set("scheme", object(LOAN));

        sendSet(set.toString(), null).expectStatus().isOk();
    }

    private ObjectNode withOrigin(ObjectNode scheme) {
        var sent = scheme.deepCopy();
        sent.putObject("origin").put("kind", "entered-by-hand");
        return sent;
    }

    private WebTestClient.ResponseSpec add(ObjectNode scheme, @Nullable String person) {
        return webTestClient
                .post()
                .uri("/v1/schemes")
                .headers(headers -> {
                    headers.setBearerAuth(token().roles(Roles.WRITE).sign());
                    if (person != null) {
                        headers.set("X-Changed-By", person);
                    }
                })
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(scheme.toString())
                .exchange();
    }

    private WebTestClient.ResponseSpec change(ObjectNode scheme, String ifMatch, @Nullable String person) {
        return webTestClient
                .put()
                .uri("/v1/schemes/" + scheme.get("id").asString())
                .headers(headers -> {
                    headers.setBearerAuth(token().roles(Roles.WRITE).sign());
                    headers.set("If-Match", ifMatch);
                    if (person != null) {
                        headers.set("X-Changed-By", person);
                    }
                })
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(scheme.toString())
                .exchange();
    }

    private WebTestClient.ResponseSpec sendSet(String set, @Nullable String person) {
        return webTestClient
                .post()
                .uri("/v1/scheme-changes")
                .headers(headers -> {
                    headers.setBearerAuth(token().roles(Roles.WRITE).sign());
                    if (person != null) {
                        headers.set("X-Changed-By", person);
                    }
                })
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(set)
                .exchange();
    }

    private String set(String mode, ObjectNode scheme, @Nullable Integer version) {
        var set = jsonMapper.createObjectNode().put("mode", mode);
        set.putObject("origin").put("kind", "workbook").put("reference", "one-platform-workbook");
        var item = set.putArray("changes").addObject();
        item.set("scheme", scheme.deepCopy());
        if (version != null) {
            item.put("version", version);
        }
        return set.toString();
    }

    private Optional<String> checkedBy(String id) {
        return jdbcClient
                .sql("select checked_by from schemes where id = :id")
                .param("id", id)
                .query(String.class)
                .optional();
    }

    private List<Map<String, Object>> changes() {
        return jdbcClient
                .sql("select * from scheme_changes order by id")
                .query()
                .listOfRows();
    }

    private ObjectNode object(String json) {
        return (ObjectNode) jsonMapper.readTree(json);
    }

    private JsonNode json(WebTestClient.ResponseSpec response) {
        return jsonMapper.readTree(
                response.expectStatus().isOk().expectBody().returnResult().getResponseBody());
    }
}
