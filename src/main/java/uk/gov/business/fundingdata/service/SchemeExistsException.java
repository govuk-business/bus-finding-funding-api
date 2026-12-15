package uk.gov.business.fundingdata.service;

public final class SchemeExistsException extends ApiException {

    public SchemeExistsException(String id) {
        super("There is already a scheme with the identifier " + id + ". Nothing was saved");
    }
}
