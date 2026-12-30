package uk.gov.business.fundingdata.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.business.fundingdata.dto.Lists;
import uk.gov.business.fundingdata.jpa.repository.ListRepository;
import uk.gov.business.fundingdata.jpa.repository.ListTable;

@Service
@Transactional(readOnly = true)
public class ListService {

    private final ListRepository listRepository;

    public ListService(ListRepository listRepository) {
        this.listRepository = listRepository;
    }

    /** Every fixed list, read in one transaction so they are all from the same moment. */
    public Lists getLists() {
        return new Lists(
                listRepository.findValues(ListTable.FUNDING_TYPES),
                listRepository.findValues(ListTable.SCHEME_STATUSES),
                listRepository.findValues(ListTable.SOURCE_TYPES),
                listRepository.findValues(ListTable.SECTORS),
                listRepository.findValues(ListTable.PURPOSES),
                listRepository.findValues(ListTable.BUSINESS_STAGES),
                listRepository.findValues(ListTable.LEGAL_STRUCTURES),
                listRepository.findValues(ListTable.SPEND_TYPES),
                listRepository.findValues(ListTable.SUPPORT_SPEEDS),
                listRepository.findAreas(),
                listRepository.findAreaGroups());
    }
}
