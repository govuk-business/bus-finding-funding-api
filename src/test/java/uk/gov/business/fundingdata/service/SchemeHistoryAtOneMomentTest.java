package uk.gov.business.fundingdata.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.doAnswer;

import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.business.fundingdata.integration.IntegrationTestBase;
import uk.gov.business.fundingdata.jpa.repository.SchemeHistoryRepository;

/** Adds a scheme at the worst moment: after its history has been read, and before the check that it exists. */
class SchemeHistoryAtOneMomentTest extends IntegrationTestBase {

    private static final String GRANT = """
            {"id": "just-added", "type": "grant", "name": "Just added", "provider": "Example",
             "summary": "Example", "url": "https://www.example.com", "status": "open", "checkedOn": "2026-12-15",
             "eligibility": ["Example"], "origin": {"kind": "entered-by-hand"}}""";

    @Autowired
    private SchemeService schemeService;

    @Autowired
    private JsonMapper jsonMapper;

    @MockitoSpyBean
    private SchemeHistoryRepository historyRepository;

    @Test
    void schemeAddedWhileItsHistoryIsReadIsNotSaidToHaveNone() {
        doAnswer(call -> {
                    var versions = call.callRealMethod();
                    // On another thread, so in a transaction of its own
                    CompletableFuture.runAsync(() -> schemeService.addScheme(
                                    jsonMapper.readTree(GRANT),
                                    ChangedBy.of("funding-admin", "token-1", "sam.jones@dsit.gov.uk")))
                            .join();
                    return versions;
                })
                .doCallRealMethod()
                .when(historyRepository)
                .findVersions("just-added");

        // As it was when the request began: not there yet
        assertThatExceptionOfType(SchemeNotFoundException.class)
                .isThrownBy(() -> schemeService.getHistory("just-added"));
        assertThat(schemeService.getHistory("just-added").count()).isEqualTo(1);
    }
}
