package uk.gov.business.fundingdata.service;

import java.util.List;

public final class UnknownFilterException extends ApiException {

    /**
     * @param filters the filters the endpoint takes, which can be none
     * @param unknown the filters that were sent and are not among them
     */
    public UnknownFilterException(List<String> filters, List<String> unknown) {
        super(message(filters, unknown));
    }

    private static String message(List<String> filters, List<String> unknown) {
        String notRecognised = "Not recognised: " + String.join(", ", unknown);
        return filters.isEmpty()
                ? "This takes no filters. " + notRecognised
                : "Filter by %s. %s".formatted(String.join(", ", filters), notRecognised);
    }
}
