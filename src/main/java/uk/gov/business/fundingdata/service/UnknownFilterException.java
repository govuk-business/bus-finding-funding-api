package uk.gov.business.fundingdata.service;

import java.util.List;

public final class UnknownFilterException extends ApiException {

    public UnknownFilterException(List<String> filters, List<String> unknown) {
        super("Filter by %s. Not recognised: %s".formatted(String.join(", ", filters), String.join(", ", unknown)));
    }
}
