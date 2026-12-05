package uk.gov.business.fundingdata.service;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.business.fundingdata.constants.FundingType;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.dto.SchemeList;
import uk.gov.business.fundingdata.jpa.repository.SchemeRepository;
import uk.gov.business.fundingdata.jpa.repository.SchemeRow;

@Service
@Transactional(readOnly = true)
public class SchemeService {

    private final SchemeRepository schemeRepository;

    public SchemeService(SchemeRepository schemeRepository) {
        this.schemeRepository = schemeRepository;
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
}
