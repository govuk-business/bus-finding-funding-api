package uk.gov.business.fundingdata.service;

import java.util.List;
import java.util.stream.Collectors;
import uk.gov.business.fundingdata.dto.ProblemError;

/** A set of changes that breaks a rule, or that has a scheme that does. */
public final class InvalidChangeSetException extends ApiException {

    private final List<ProblemError> errors;

    public InvalidChangeSetException(List<ProblemError> errors) {
        super(summary(errors));
        this.errors = List.copyOf(errors);
    }

    /** Every problem found, with the set and with each scheme in it. */
    public List<ProblemError> getErrors() {
        return errors;
    }

    private static String summary(List<ProblemError> errors) {
        var ids = errors.stream().map(ProblemError::schemeId).collect(Collectors.toSet());
        // Not said if any problem is with the set itself, or with a scheme whose ID is not known.
        int schemes = ids.contains(null) ? 0 : ids.size();
        String problems = errors.size() == 1 ? "1 problem" : errors.size() + " problems";
        String where = schemes == 0 ? "" : schemes == 1 ? " in 1 scheme" : " in " + schemes + " schemes";
        return problems + where + ". Nothing was saved";
    }
}
