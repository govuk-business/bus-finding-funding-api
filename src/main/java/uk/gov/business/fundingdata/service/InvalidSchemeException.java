package uk.gov.business.fundingdata.service;

import java.util.List;
import uk.gov.business.fundingdata.dto.ProblemError;

public final class InvalidSchemeException extends ApiException {

    private final List<ProblemError> errors;

    public InvalidSchemeException(List<ProblemError> errors) {
        super("%d %s. Nothing was saved".formatted(errors.size(), errors.size() == 1 ? "problem" : "problems"));
        this.errors = List.copyOf(errors);
    }

    /** Every problem found with the scheme. */
    public List<ProblemError> getErrors() {
        return errors;
    }
}
