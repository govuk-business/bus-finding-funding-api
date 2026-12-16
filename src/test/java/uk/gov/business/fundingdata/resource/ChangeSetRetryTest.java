package uk.gov.business.fundingdata.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.integration.IntegrationTestBase;
import uk.gov.business.fundingdata.jpa.repository.SchemeWriter;

/** Adds a scheme between two of the queries that a set of changes makes, which cannot be timed from outside. */
@DisplayName("POST /v1/scheme-changes, when a scheme is added just after the set has locked its schemes")
class ChangeSetRetryTest extends IntegrationTestBase {

    private static final String SCHEME = """
            {
              "id": "new-loan", "type": "loan", "name": "New loan", "provider": "Example Lender", "summary": "A loan",
              "url": "https://www.example.com/loan", "status": "open", "checkedOn": "2026-12-01",
              "eligibility": ["First"]%s
            }""";

    @MockitoSpyBean
    private SchemeWriter schemeWriter;

    // The set has not locked the scheme, so it must not change it. It starts again, and locks it.
    @Test
    void setIsTriedAgain() {
        var added = new AtomicBoolean();
        doAnswer(invocation -> {
                    var locked = invocation.callRealMethod();
                    if (added.compareAndSet(false, true)) {
                        // Handled by another thread, so in a transaction of its own
                        post("/v1/schemes", SCHEME.formatted("""
                                , "origin": {"kind": "workbook", "reference": "one-platform-workbook"}"""))
                                .expectStatus()
                                .isCreated();
                    }
                    return locked;
                })
                .when(schemeWriter)
                .lock(anyCollection());

        post("/v1/scheme-changes", """
                {"mode": "check-only", "origin": {"kind": "workbook", "reference": "one-platform-workbook"},
                  "changes": [{"scheme": %s}]}""".formatted(SCHEME.formatted("")))
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.results[0].outcome")
                .isEqualTo("unchanged")
                .jsonPath("$.results[0].version")
                .isEqualTo(1);

        assertThat(added).isTrue();
        verify(schemeWriter, times(2)).lock(anyCollection());
    }

    private WebTestClient.ResponseSpec post(String uri, String body) {
        return webTestClient
                .post()
                .uri(uri)
                .headers(setAuthorisation(Roles.WRITE))
                .header("X-Changed-By", "sam.jones@dsit.gov.uk")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange();
    }
}
