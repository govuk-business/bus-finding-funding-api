package uk.gov.business.fundingdata.constants;

/**
 * The roles a token can carry. Each endpoint states the role it needs.
 */
public final class Roles {

    /** Allows the funding schemes to be read. */
    public static final String READ = "FUNDING_DATA__RO";

    /**
     * Allows the funding schemes to be changed, and read as well. It counts only in a token signed with a key
     * that is allowed to carry it: see {@code WriteKeyValidator} in the {@code config} package.
     */
    public static final String WRITE = "FUNDING_DATA__RW";

    /**
     * Allows one thing: recording that the page of a scheme was read and had not changed. The schemes can be read as
     * well. Like the write role, it counts only in a token signed with a key that is allowed to carry it.
     */
    public static final String PAGE_UNCHANGED = "FUNDING_DATA__PAGE_UNCHANGED__RW";

    private Roles() {}
}
