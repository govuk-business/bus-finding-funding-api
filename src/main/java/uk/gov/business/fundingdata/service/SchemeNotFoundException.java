package uk.gov.business.fundingdata.service;

public final class SchemeNotFoundException extends ApiException {

    public SchemeNotFoundException(String id) {
        super("There is no scheme with the identifier " + id);
    }
}
