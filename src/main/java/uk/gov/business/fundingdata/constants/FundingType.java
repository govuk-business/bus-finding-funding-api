package uk.gov.business.fundingdata.constants;

import java.util.List;
import java.util.stream.Stream;

/**
 * The types of funding. The same list is held in the {@code funding_types} table, and a test checks the two
 * match.
 */
public enum FundingType {
    LOAN("loan", "Loan", List.of("interestRate", "repaymentTerm", "fees")),
    GRANT("grant", "Grant", List.of("contribution", "paidInArrears", "subsidyControlApplies")),
    EQUITY(
            "equity",
            "Equity investment",
            List.of("investmentType", "ownershipExchangeRequired", "followOnInvestmentAvailable"));

    private static final List<String> CODES =
            Stream.of(values()).map(FundingType::getCode).toList();

    private final String code;
    private final String description;
    private final List<String> details;

    FundingType(String code, String description, List<String> details) {
        this.code = code;
        this.description = description;
        this.details = details;
    }

    /** The value used in the database and in the published format. */
    public String getCode() {
        return code;
    }

    public String getDescription() {
        return description;
    }

    /**
     * The properties of a scheme that only a scheme of this type can have. The API refuses them on any other, and
     * the specification marks each with its type.
     */
    public List<String> getDetails() {
        return details;
    }

    /** The code of every type, in the order they are listed here. */
    public static List<String> codes() {
        return CODES;
    }
}
