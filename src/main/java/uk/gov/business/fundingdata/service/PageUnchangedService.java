package uk.gov.business.fundingdata.service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import uk.gov.business.fundingdata.dto.ProblemError;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.jpa.repository.PageUnchangedRepository;
import uk.gov.business.fundingdata.jpa.repository.SchemeRepository;
import uk.gov.business.fundingdata.jpa.repository.SchemeWriter;

/**
 * Records that a scheme's page was read and had not changed. It is held beside the scheme and is not a change to it, so it
 * makes no new version, and nobody who is changing the scheme at the time has to begin again.
 */
@Service
public class PageUnchangedService {

    private static final ZoneId UNITED_KINGDOM = ZoneId.of("Europe/London");

    private final SchemeRepository schemeRepository;
    private final SchemeWriter schemeWriter;
    private final PageUnchangedRepository pageUnchangedRepository;

    public PageUnchangedService(
            SchemeRepository schemeRepository,
            SchemeWriter schemeWriter,
            PageUnchangedRepository pageUnchangedRepository) {
        this.schemeRepository = schemeRepository;
        this.schemeWriter = schemeWriter;
        this.pageUnchangedRepository = pageUnchangedRepository;
    }

    /**
     * Records the day a scheme's page was read. If anything is wrong, nothing is saved.
     *
     * @param sent what was sent, which has not been checked
     * @param service the client the token was issued to
     * @param tokenId the token's own identifier
     */
    @Transactional
    public void record(String id, JsonNode sent, String service, String tokenId) {
        // Waits for any change to the scheme to end, as that could give it another page.
        if (!schemeWriter.lock(id)) {
            throw new SchemeNotFoundException(id);
        }
        Scheme scheme = schemeRepository
                .findById(id)
                .orElseThrow(() -> new SchemeNotFoundException(id))
                .scheme();

        var problems = new ArrayList<ProblemError>();
        if (!sent.isObject()) {
            problems.add(new ProblemError(null, "wrong-type", "Send a JSON object with url and unchangedOn"));
            throw new InvalidPageUnchangedException(problems);
        }
        var properties = new SentProperties(sent, "", problems);
        String url = properties.requiredText("url");
        LocalDate unchangedOn = properties.requiredDate("unchangedOn");
        properties.refuseOthers();

        boolean otherPage = url != null && !url.equals(scheme.url());
        if (otherPage) {
            properties.problem("url", "other-page", "This is not the page the scheme has now");
        }
        if (unchangedOn != null && unchangedOn.isAfter(LocalDate.now(UNITED_KINGDOM))) {
            properties.problem("unchangedOn", "in-future", "unchangedOn must not be in the future");
        }
        LocalDate held = scheme.pageUnchangedOn();
        // The day held is about the page the scheme has now, and says nothing about another.
        if (!otherPage && unchangedOn != null && held != null && unchangedOn.isBefore(held)) {
            properties.problem(
                    "unchangedOn", "before-held", "unchangedOn must not be before %s, which is held".formatted(held));
        }
        if (url == null || unchangedOn == null || !problems.isEmpty()) {
            throw new InvalidPageUnchangedException(problems);
        }
        pageUnchangedRepository.save(id, url, unchangedOn, service, tokenId);
    }
}
