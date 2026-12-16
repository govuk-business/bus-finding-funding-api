package uk.gov.business.fundingdata.service;

/** A scheme can be changed only by someone who says which version of it they read. */
public final class VersionNotGivenException extends ApiException {

    public VersionNotGivenException() {
        super("Read the scheme first, and send its ETag in the If-Match header. Nothing was saved");
    }
}
