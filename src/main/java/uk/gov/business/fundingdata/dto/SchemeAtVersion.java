package uk.gov.business.fundingdata.dto;

/**
 * A scheme, and the number of the version it is at. The two are read together, so that they always match. The
 * scheme is the body of a response, and the version its {@code ETag} header.
 *
 * @param version the number of changes in the scheme's history. It is 0 only for a scheme that was put in the
 *     database by hand
 */
public record SchemeAtVersion(Scheme scheme, int version) {}
