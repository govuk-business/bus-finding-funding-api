package uk.gov.business.fundingdata.jpa.repository;

/**
 * The tables that each hold one fixed list, as a code and a name. The migrations fill them.
 *
 * <p>Areas and groups of them are not here. They have more than a code and a name, and are read by
 * {@link ListRepository#findAreas()} and {@link ListRepository#findAreaGroups()}.
 */
public enum ListTable {
    FUNDING_TYPES("funding_types"),
    SCHEME_STATUSES("scheme_statuses"),
    SOURCE_TYPES("source_types"),
    SECTORS("sectors"),
    PURPOSES("purposes"),
    BUSINESS_STAGES("business_stages"),
    LEGAL_STRUCTURES("legal_structures"),
    SPEND_TYPES("spend_types"),
    SUPPORT_SPEEDS("support_speeds");

    private final String tableName;

    ListTable(String tableName) {
        this.tableName = tableName;
    }

    public String getTableName() {
        return tableName;
    }
}
