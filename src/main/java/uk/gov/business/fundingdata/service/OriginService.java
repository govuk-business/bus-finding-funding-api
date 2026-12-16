package uk.gov.business.fundingdata.service;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.business.fundingdata.constants.OriginKind;
import uk.gov.business.fundingdata.dto.SchemeOrigin;
import uk.gov.business.fundingdata.dto.SchemeOrigins;
import uk.gov.business.fundingdata.jpa.repository.OriginRepository;

@Service
@Transactional(readOnly = true)
public class OriginService {

    private final OriginRepository originRepository;

    public OriginService(OriginRepository originRepository) {
        this.originRepository = originRepository;
    }

    /** Lists the schemes that match every filter, and where each came from. A filter that is null is not used. */
    public SchemeOrigins getOrigins(@Nullable String id, @Nullable String kind, @Nullable String reference) {
        if (kind != null && OriginKind.of(kind).isEmpty()) {
            throw new InvalidFilterException("kind must be one of " + String.join(", ", OriginKind.codes()));
        }
        List<SchemeOrigin> schemes = originRepository.findAll(id, kind, reference);
        return new SchemeOrigins(schemes.size(), schemes);
    }
}
