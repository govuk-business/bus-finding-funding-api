package uk.gov.business.fundingdata.service;

import java.util.List;
import org.jspecify.annotations.Nullable;
import uk.gov.business.fundingdata.dto.Origin;
import uk.gov.business.fundingdata.dto.Scheme;

/**
 * A scheme that was sent to the API and has passed every check.
 *
 * @param scheme the scheme in the published format
 * @param areaCodes the codes of its areas, which the published format gives partly by name
 * @param origin where it came from, which is not published
 * @param sourceType how it was found, which is not published
 * @param checkedBy who last checked its details, which is not published
 */
record CheckedScheme(
        Scheme scheme,
        List<String> areaCodes,
        Origin origin,
        @Nullable String sourceType,
        @Nullable String checkedBy) {}
