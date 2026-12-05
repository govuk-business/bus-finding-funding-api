package uk.gov.business.fundingdata.service;

import java.util.List;
import uk.gov.business.fundingdata.constants.FundingType;

public final class InvalidTypeException extends ApiException {

    public InvalidTypeException(List<String> unknownTypes) {
        super("type must be one of %s. Not recognised: %s"
                .formatted(String.join(", ", FundingType.codes()), String.join(", ", unknownTypes)));
    }
}
