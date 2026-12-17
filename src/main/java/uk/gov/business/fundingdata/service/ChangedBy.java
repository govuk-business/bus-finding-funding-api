package uk.gov.business.fundingdata.service;

import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Who made a change.
 *
 * @param service the client the token was issued to
 * @param tokenId the token's own identifier
 * @param person the work email address of the person signed in to that client, or null when people are not recorded
 *     (see {@link WhoMadeChanges}). The client says who it was, and the API cannot check it. That is why the write
 *     role is limited to named keys: see application ADR-008
 */
public record ChangedBy(
        String service, String tokenId, @Nullable String person) {

    /** The header a client names the person in. */
    public static final String HEADER = "X-Changed-By";

    // Enough to catch a name or an identifier sent by mistake. Only a message to it can show an address is real.
    // No part between the dots can hold a dot itself, so there is only one way to match an address, and a long one
    // made to be slow is not.
    private static final Pattern EMAIL =
            Pattern.compile("[^@\\s\\p{Cntrl}]+@[^@.\\s\\p{Cntrl}]+(?:\\.[^@.\\s\\p{Cntrl}]+)+");

    // The longest an email address can be.
    private static final int MAX_LENGTH = 254;

    /**
     * @param person the value of the header, or null if it was not sent
     * @throws PersonNotGivenException if it is not an email address
     */
    public static ChangedBy of(String service, String tokenId, @Nullable String person) {
        if (person == null
                || person.length() > MAX_LENGTH
                || !EMAIL.matcher(person).matches()) {
            throw new PersonNotGivenException();
        }
        return new ChangedBy(service, tokenId, person);
    }

    /** A change whose person is not recorded. */
    public static ChangedBy withoutPerson(String service, String tokenId) {
        return new ChangedBy(service, tokenId, null);
    }
}
