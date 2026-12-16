package uk.gov.business.fundingdata.service;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import uk.gov.business.fundingdata.dto.Areas;
import uk.gov.business.fundingdata.dto.Origin;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.dto.SchemeOrigin;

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
        @Nullable String checkedBy) {

    private static final Set<String> CLOSED = Set.of("closed-cyclical", "closed-permanent");

    HeldScheme(Scheme scheme, SchemeOrigin notPublished) {
        this(scheme, notPublished.origin(), notPublished.sourceType(), notPublished.checkedBy());
    }

    /**
     * The codes of the areas to save for a change to this scheme, or null to leave those held as they are.
     *
     * <p>A county is published as its districts. If the areas are the same, a scheme held for a county stays so. No
     * areas at all means the whole of the United Kingdom. A county with no districts is published as empty areas.
     */
    @Nullable List<String> areaCodesToSave(CheckedScheme checked) {
        boolean sameAreas = (checked.scheme().areas() == null) == (scheme.areas() == null)
                && areas(checked.scheme()).equals(areas(scheme));
        return sameAreas ? null : checked.areaCodes();
    }

    /**
     * Whether a change has left everything the same. The scheme is compared as published, so that a list sent in
     * another order, or a null, is not taken as a change.
     *
     * @param after the scheme as it is published after the change
     * @param checked the change that was made
     */
    boolean isSame(Scheme after, CheckedScheme checked) {
        return after.equals(scheme)
                && Objects.equals(checked.sourceType(), sourceType)
                && Objects.equals(checked.checkedBy(), checkedBy);
    }

    /** The kind of change that is recorded. */
    String kindOfChange(Scheme after) {
        return !after.status().equals(scheme.status()) && CLOSED.contains(after.status()) ? "closed" : "changed";
    }

    private static List<Set<String>> areas(Scheme scheme) {
        Areas areas = scheme.areas();
        return areas == null
                ? List.of(Set.of(), Set.of(), Set.of())
                : List.of(all(areas.countries()), all(areas.regions()), all(areas.localAuthorities()));
    }

    private static Set<String> all(@Nullable List<String> names) {
        return names == null ? Set.of() : Set.copyOf(names);
    }
}
