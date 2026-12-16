package uk.gov.business.fundingdata.service;

import java.util.List;
import uk.gov.business.fundingdata.dto.ProblemError;

/** Schemes in a set are not as they were when the set was checked. */
public final class ChangeSetOutOfDateException extends ApiException {

    private final List<ProblemError> errors;

    /** @param errors one for each scheme that is not as it was */
    public ChangeSetOutOfDateException(List<ProblemError> errors) {
        super("%s changed since the set was checked. Check the set again. Nothing was saved"
                .formatted(errors.size() == 1 ? "1 scheme has" : errors.size() + " schemes have"));
        this.errors = List.copyOf(errors);
    }

    public List<ProblemError> getErrors() {
        return errors;
    }
}
