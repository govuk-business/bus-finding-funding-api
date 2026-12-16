package uk.gov.business.fundingdata.service;

/** A change was made from a copy of the scheme that is out of date. */
public final class SchemeChangedException extends ApiException {

    public SchemeChangedException() {
        super("The scheme has changed since you read it. Read it again and make your change to the new copy. "
                + "Nothing was saved");
    }
}
