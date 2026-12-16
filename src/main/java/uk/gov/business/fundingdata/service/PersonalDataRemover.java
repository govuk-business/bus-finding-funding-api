package uk.gov.business.fundingdata.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import uk.gov.business.fundingdata.config.PersonalDataProperties;
import uk.gov.business.fundingdata.jpa.repository.SchemeHistoryRepository;

/**
 * Removes personal data from the history of every scheme once it has been kept for long enough. It runs by itself soon
 * after the API starts, and then several times a day, so that one failure does not keep anything for a day too long.
 * More than one copy of the API can run it at once.
 */
@Service
public class PersonalDataRemover {

    private static final Logger log = LoggerFactory.getLogger(PersonalDataRemover.class);

    private final SchemeHistoryRepository historyRepository;
    private final PersonalDataProperties properties;

    public PersonalDataRemover(SchemeHistoryRepository historyRepository, PersonalDataProperties properties) {
        this.historyRepository = historyRepository;
        this.properties = properties;
    }

    @Scheduled(
            initialDelayString = "${funding-data.personal-data.first-removal-after}",
            fixedDelayString = "${funding-data.personal-data.removed-every}")
    public void remove() {
        try {
            int records = historyRepository.removePersonalData(properties.keptFor());
            log.info(
                    "Removed personal data kept for {} from the history of schemes. Records changed: {}",
                    properties.keptFor(),
                    records);
        } catch (RuntimeException e) {
            // Not thrown again, so that this is the only report of it. The next run tries again.
            log.error("Personal data could not be removed from the history of schemes", e);
        }
    }
}
