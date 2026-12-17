package uk.gov.business.fundingdata.service;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Whether a change records who made it: the person signed in to the client, and who last checked the scheme. It is
 * off on Heroku, which is not approved to hold staff email addresses, and on in AWS. Either way, the client and the
 * token that made a change are recorded. See Jira FF-266.
 */
@Component
public class WhoMadeChanges {

    private static final Logger log = LoggerFactory.getLogger(WhoMadeChanges.class);

    private final boolean recorded;

    public WhoMadeChanges(@Value("${funding-data.record-who-made-changes}") boolean recorded) {
        this.recorded = recorded;
        if (recorded) {
            log.info("Recording who made each change to a scheme (RECORD_WHO_MADE_CHANGES is on)");
        } else {
            log.info("Not recording who made each change to a scheme (RECORD_WHO_MADE_CHANGES is off)");
        }
    }

    /** True if a change records the person who made it, and who last checked the scheme. */
    public boolean recorded() {
        return recorded;
    }

    /**
     * Who made a change. When people are not recorded, the person is left out, and the header is not read at all.
     *
     * @param person the value of the {@link ChangedBy#HEADER} header, or null if it was not sent
     * @throws PersonNotGivenException if people are recorded and it is not an email address
     */
    public ChangedBy changedBy(String service, String tokenId, @Nullable String person) {
        return recorded ? ChangedBy.of(service, tokenId, person) : ChangedBy.withoutPerson(service, tokenId);
    }
}
