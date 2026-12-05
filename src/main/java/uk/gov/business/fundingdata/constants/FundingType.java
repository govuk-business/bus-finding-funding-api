package uk.gov.business.fundingdata.constants;

import java.util.List;
import java.util.stream.Stream;

/**
 * The types of funding. The same list is held in the {@code funding_types} table, and a test checks the two
 * match.
 */
public enum FundingType {
    LOAN("loan", "Loan"),
    GRANT("grant", "Grant"),
    EQUITY("equity", "Equity investment");

    private static final List<String> CODES =
            Stream.of(values()).map(FundingType::getCode).toList();

    private final String code;
    private final String description;

    FundingType(String code, String description) {
        this.code = code;
        this.description = description;
    }

    /** The value used in the database and in the published format. */
    public String getCode() {
        return code;
    }

    public String getDescription() {
        return description;
    }

    /** The code of every type, in the order they are listed here. */
    public static List<String> codes() {
        return CODES;
    }
}
