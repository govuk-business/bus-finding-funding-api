package uk.gov.business.fundingdata.jpa.repository;

import uk.gov.business.fundingdata.dto.Scheme;

/**
 * A scheme as it is read from the database.
 *
 * @param example whether the scheme is made up for testing
 */
public record SchemeRow(Scheme scheme, boolean example) {}
