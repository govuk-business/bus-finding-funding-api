package uk.gov.business.fundingdata.service;

public final class PersonNotGivenException extends ApiException {

    // The value sent is not repeated, because it may be about a person.
    public PersonNotGivenException() {
        super("Send the signed-in person's work email address in the " + ChangedBy.HEADER + " header");
    }
}
