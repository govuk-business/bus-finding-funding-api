package uk.gov.business.fundingdata.service;

import java.util.List;
import uk.gov.business.fundingdata.dto.ProblemError;

/** What was sent about a page that has not changed is wrong, or is not true of the scheme as it is now. */
public final class InvalidPageUnchangedException extends ApiException {

    private final List<ProblemError> errors;

    public InvalidPageUnchangedException(List<ProblemError> errors) {
        super("%d %s. Nothing was saved".formatted(errors.size(), errors.size() == 1 ? "problem" : "problems"));
        this.errors = List.copyOf(errors);
    }

    /** Every problem found with the request. */
    public List<ProblemError> getErrors() {
        return errors;
    }
}
