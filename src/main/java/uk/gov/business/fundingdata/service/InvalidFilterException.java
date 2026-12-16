package uk.gov.business.fundingdata.service;

/** A filter that the endpoint takes was sent in a way that it cannot use. */
public final class InvalidFilterException extends ApiException {

    public InvalidFilterException(String message) {
        super(message);
    }
}
