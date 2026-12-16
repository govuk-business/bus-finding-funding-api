package uk.gov.business.fundingdata.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.jspecify.annotations.Nullable;

/**
 * Where a scheme came from. {@code OpenApiConfiguration} describes it in the specification, because which
 * properties it has depends on its kind.
 *
 * @param kind the code of an {@code OriginKind}
 * @param reference the source's own reference. Null only for a scheme that was entered by hand
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Origin(String kind, @Nullable String reference) {

    /** The most characters a reference can have. The database has the same limit. */
    public static final int LONGEST_REFERENCE = 500;
}
