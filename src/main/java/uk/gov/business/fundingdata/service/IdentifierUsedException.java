package uk.gov.business.fundingdata.service;

/** A scheme was sent with the identifier of one that is no longer held, whose history it would be added to. */
public final class IdentifierUsedException extends ApiException {

    public IdentifierUsedException(String id) {
        super("The identifier " + id + " was used by a scheme that is no longer held. Use a different one. "
                + "Nothing was saved");
    }
}
