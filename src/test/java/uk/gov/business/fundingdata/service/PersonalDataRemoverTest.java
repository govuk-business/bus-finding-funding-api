package uk.gov.business.fundingdata.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.token;

import java.time.Duration;
import java.time.Period;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.business.fundingdata.config.PersonalDataProperties;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.integration.IntegrationTestBase;
import uk.gov.business.fundingdata.jpa.repository.SchemeHistoryRepository;

@DisplayName("Personal data in the history")
@ExtendWith(OutputCaptureExtension.class)
class PersonalDataRemoverTest extends IntegrationTestBase {

    private static final String PERSON = "sam.jones@dsit.gov.uk";
    private static final String CHECKER = "Example checker";

    private static final String SCHEME = """
            {
              "id": "new-loan", "type": "loan", "name": "%s", "provider": "Example Lender", "summary": "A loan",
              "url": "https://www.example.com/loan", "status": "open", "checkedOn": "2026-12-01",
              "eligibility": ["First"], "checkedBy": "Example checker", "sourceType": "flagship-national",
              "origin": {"kind": "entered-by-hand"}
            }""";

    @Autowired
    private PersonalDataRemover remover;

    @Autowired
    private ScheduledTaskHolder scheduledTasks;

    @Autowired
    private JsonMapper jsonMapper;

    // Three versions: two years old, a minute short of two years, and new.
    @BeforeEach
    void changeScheme() {
        send(HttpMethod.POST, "/v1/schemes", "First name", null).expectStatus().isCreated();
        send(HttpMethod.PUT, "/v1/schemes/new-loan", "Second name", "\"1\"")
                .expectStatus()
                .isOk();
        send(HttpMethod.PUT, "/v1/schemes/new-loan", "Third name", "\"2\"")
                .expectStatus()
                .isOk();
        makeOlder(1, "2 years");
        makeOlder(2, "2 years -1 minutes");
    }

    @Test
    void isRemovedTwoYearsAfterTheChangeAndTheRestIsKept() {
        var before = history();
        var recordsBefore = records();

        remover.remove();

        var after = history();
        assertThat(after.get("count").asInt()).isEqualTo(3);
        assertThat(after.at("/versions/0")).isEqualTo(before.at("/versions/0"));
        assertThat(after.at("/versions/1")).isEqualTo(before.at("/versions/1"));
        assertThat(after.at("/versions/1/person").asString()).isEqualTo(PERSON);
        assertThat(after.at("/versions/1/checkedBy").asString()).isEqualTo(CHECKER);
        assertThat(after.at("/versions/2").propertyNames())
                .containsExactly("version", "change", "changedAt", "service", "tokenId", "sourceType", "scheme");

        // Everything else in the table is the same, whether or not it is in the history that is given
        var recordsAfter = records();
        assertThat(recordsAfter.getFirst().get("personal_data_removed_at")).isNotNull();
        for (var column : List.of("person", "checked_by", "personal_data_removed_at")) {
            recordsBefore.getFirst().remove(column);
            recordsAfter.getFirst().remove(column);
        }
        assertThat(recordsAfter).usingRecursiveComparison().isEqualTo(recordsBefore);
    }

    @Test
    void isRemovedOnce() {
        remover.remove();
        var records = records();

        remover.remove();

        assertThat(records()).usingRecursiveComparison().isEqualTo(records);
    }

    // The record of a scheme that an import put in the database has nobody who made the change.
    @Test
    void nameOfCheckerIsRemovedFromRecordOfImportToo() {
        jdbcClient
                .sql("update schemes set checked_by = 'Example checker' where id = 'example-growth-loan'")
                .update();
        recordLoaded();
        jdbcClient
                .sql(
                        "update scheme_changes set changed_at = now() - interval '3 years' where scheme_id = 'example-growth-loan'")
                .update();

        remover.remove();

        assertThat(jdbcClient
                        .sql(
                                "select count(*) from scheme_changes where scheme_id = 'example-growth-loan' and checked_by is null")
                        .query(Long.class)
                        .single())
                .isEqualTo(1);
    }

    // Every migration compares each scheme with its last record. It must not take what was removed for a change, or it
    // would give the scheme a new version, and put the name back.
    @Test
    void schemeKeepsItsCheckerAndIsNotGivenNewVersionByNextMigration() {
        recordLoaded();
        makeOlder(2, "2 years");
        makeOlder(3, "2 years");
        remover.remove();

        assertThat(recordLoaded()).isZero();
        assertThat(history().get("count").asInt()).isEqualTo(3);
        assertThat(history().toString()).doesNotContain(PERSON, CHECKER);
        assertThat(json(getWithToken("/v1/scheme-origins?id=new-loan", writeToken()))
                        .at("/schemes/0/checkedBy")
                        .asString())
                .isEqualTo(CHECKER);
        get("/v1/schemes/new-loan").expectHeader().valueEquals("ETag", "\"3\"");

        // A real change is still recorded
        jdbcClient
                .sql("update schemes set name = 'Fourth name' where id = 'new-loan'")
                .update();
        assertThat(recordLoaded()).isEqualTo(1);
    }

    @Test
    void schemeCanStillBeChanged() {
        makeOlder(3, "2 years");
        remover.remove();

        send(HttpMethod.PUT, "/v1/schemes/new-loan", "Fourth name", "\"3\"")
                .expectStatus()
                .isOk();

        assertThat(history().at("/versions/0/version").asInt()).isEqualTo(4);
        assertThat(history().at("/versions/0/person").asString()).isEqualTo(PERSON);
    }

    // A change can name nobody, when the API does not record who made it (migration V10, FF-266). The API refuses one
    // when it does. But a record cannot say its personal data was removed while the data is still there.
    @Test
    void recordCannotSayItsPersonalDataWasRemovedWhileItIsStillThere() {
        var change = "update scheme_changes set personal_data_removed_at = now()";
        assertThatThrownBy(() -> jdbcClient.sql(change).update()).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void howManyIsLoggedAndNotWhose(CapturedOutput output) {
        remover.remove();
        remover.remove();

        assertThat(output.getOut())
                .contains("Removed personal data kept for P2Y from the history of schemes. Records changed: 1")
                .contains("Removed personal data kept for P2Y from the history of schemes. Records changed: 0")
                .doesNotContain(PERSON, CHECKER);
    }

    @Test
    void failureIsLoggedAndNextRunIsNotStopped(CapturedOutput output) {
        var repository = mock(SchemeHistoryRepository.class);
        when(repository.removePersonalData(any())).thenThrow(new DataAccessResourceFailureException("No database"));
        var settings = new PersonalDataProperties(Period.ofYears(2));

        new PersonalDataRemover(repository, settings).remove();

        assertThat(output.getOut())
                .contains("ERROR", "Personal data could not be removed from the history of schemes", "No database");
    }

    @Test
    void isRemovedSeveralTimesDayWithoutAnyoneStartingIt() {
        assertThat(scheduledTasks.getScheduledTasks())
                .filteredOn(task -> task.toString().contains("PersonalDataRemover.remove"))
                .singleElement()
                .satisfies(task -> assertThat(task.getTask())
                        .isInstanceOfSatisfying(
                                FixedDelayTask.class,
                                delay -> assertThat(delay.getIntervalDuration()).isEqualTo(Duration.ofHours(6))));
    }

    private WebTestClient.ResponseSpec send(HttpMethod method, String uri, String name, String ifMatch) {
        return webTestClient
                .method(method)
                .uri(uri)
                .headers(setAuthorisation(Roles.WRITE))
                .headers(headers -> {
                    headers.set("X-Changed-By", PERSON);
                    if (ifMatch != null) {
                        headers.set("If-Match", ifMatch);
                    }
                })
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(SCHEME.formatted(name))
                .exchange();
    }

    private void makeOlder(int version, String age) {
        assertThat(jdbcClient
                        .sql("""
                                update scheme_changes set changed_at = now() - cast(:age as interval)
                                where id = (select id from scheme_changes where scheme_id = 'new-loan'
                                  order by id offset :before limit 1)""")
                        .param("age", age)
                        .param("before", version - 1)
                        .update())
                .isEqualTo(1);
    }

    private int recordLoaded() {
        return jdbcClient
                .sql("select record_loaded_schemes()")
                .query(Integer.class)
                .single();
    }

    private List<Map<String, Object>> records() {
        return jdbcClient
                .sql("select *, scheme::text as scheme_text from scheme_changes order by id")
                .query()
                .listOfRows();
    }

    private JsonNode history() {
        return json(getWithToken("/v1/schemes/new-loan/history", writeToken()));
    }

    private static String writeToken() {
        return token().roles(Roles.WRITE).sign();
    }

    private JsonNode json(WebTestClient.ResponseSpec response) {
        return jsonMapper.readTree(
                response.expectStatus().isOk().expectBody().returnResult().getResponseBody());
    }
}
