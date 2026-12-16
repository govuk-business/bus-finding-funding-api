package uk.gov.business.fundingdata.service;

import org.jspecify.annotations.Nullable;
import uk.gov.business.fundingdata.dto.Origin;
import uk.gov.business.fundingdata.dto.Scheme;

/**
 * A scheme as it is before a change to it.
 *
 * @param scheme the scheme in the published format
 * @param origin where it came from, which is not published
 * @param sourceType how it was found, which is not published
 * @param checkedBy who last checked its details, which is not published
 */
record HeldScheme(
        Scheme scheme,
        Origin origin,
        @Nullable String sourceType,
        @Nullable String checkedBy) {}
