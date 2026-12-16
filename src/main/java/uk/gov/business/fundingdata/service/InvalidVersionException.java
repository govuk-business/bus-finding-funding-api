package uk.gov.business.fundingdata.service;

/** The version in the {@code If-Match} header could not be read. */
public final class InvalidVersionException extends ApiException {

    public InvalidVersionException() {
        super(
                "If-Match must be the ETag of the scheme as it was read: one whole number in double quotes, such as \"4\". "
                        + "Nothing was saved");
    }
}
