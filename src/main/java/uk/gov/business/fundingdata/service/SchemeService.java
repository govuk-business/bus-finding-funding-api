package uk.gov.business.fundingdata.service;

import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import uk.gov.business.fundingdata.constants.FundingType;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.dto.SchemeHistory;
import uk.gov.business.fundingdata.dto.SchemeList;
import uk.gov.business.fundingdata.dto.SchemeVersion;
import uk.gov.business.fundingdata.jpa.SchemeEntity;
import uk.gov.business.fundingdata.jpa.repository.SchemeHistoryRepository;
import uk.gov.business.fundingdata.jpa.repository.SchemeRepository;
import uk.gov.business.fundingdata.jpa.repository.SchemeRow;
import uk.gov.business.fundingdata.jpa.repository.SchemeWriter;

@Service
@Transactional(readOnly = true)
public class SchemeService {

    private final SchemeRepository schemeRepository;
    private final SchemeHistoryRepository historyRepository;
    private final SchemeWriter schemeWriter;
    private final SchemeChecker schemeChecker;

    public SchemeService(
            SchemeRepository schemeRepository,
            SchemeHistoryRepository historyRepository,
            SchemeWriter schemeWriter,
            SchemeChecker schemeChecker) {
        this.schemeRepository = schemeRepository;
        this.historyRepository = historyRepository;
        this.schemeWriter = schemeWriter;
        this.schemeChecker = schemeChecker;
    }

    /** Lists the schemes that match the filters. A filter with no values matches every scheme. */
    public SchemeList getSchemes(List<String> types, List<String> sectors, List<String> purposes) {
        List<String> unknownTypes = types.stream()
                .filter(type -> !FundingType.codes().contains(type))
                .toList();
        if (!unknownTypes.isEmpty()) {
            throw new InvalidTypeException(unknownTypes);
        }

        List<SchemeRow> rows = schemeRepository.findAll(types, sectors, purposes);
        return new SchemeList(
                rows.stream().anyMatch(SchemeRow::example),
                rows.size(),
                rows.stream().map(SchemeRow::scheme).toList());
    }

    public Scheme getScheme(String id) {
        return schemeRepository.findById(id).orElseThrow(() -> new SchemeNotFoundException(id));
    }

    /**
     * Every version of a scheme. A scheme that is no longer held, because a copy from the old API removed it,
     * still has its history.
     *
     * <p>Both queries see the database as it was at one moment. Otherwise a scheme added between them would seem to
     * have no history.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SchemeHistory getHistory(String id) {
        List<SchemeVersion> versions = historyRepository.findVersions(id);
        if (versions.isEmpty() && !schemeRepository.exists(id)) {
            throw new SchemeNotFoundException(id);
        }
        return new SchemeHistory(id, versions.size(), versions);
    }

    /**
     * Adds a scheme, and records who added it. If anything is wrong, nothing is saved.
     *
     * @param sent the scheme as it was sent, which has not been checked
     * @return the scheme as it is now published
     */
    @Transactional
    public Scheme addScheme(JsonNode sent, ChangedBy changedBy) {
        CheckedScheme checked = schemeChecker.check(sent);
        String id = checked.scheme().id();
        if (schemeRepository.exists(id)) {
            throw new SchemeExistsException(id);
        }
        try {
            schemeWriter.add(new SchemeEntity(
                    checked.scheme(),
                    checked.areaCodes(),
                    checked.origin(),
                    checked.sourceType(),
                    checked.checkedBy()));
        } catch (DuplicateKeyException e) {
            // Another request added a scheme with the same ID after the check above.
            throw new SchemeExistsException(id);
        }
        // A copy removes a scheme and keeps its history. Another scheme with the same ID would continue that history.
        // This looks after the scheme is saved, because no copy can then begin until this transaction ends.
        if (historyRepository.exists(id)) {
            throw new IdentifierUsedException(id);
        }

        Scheme added = getScheme(id);
        schemeWriter.recordAdded(added, changedBy.service(), changedBy.tokenId(), changedBy.person());
        return added;
    }
}
