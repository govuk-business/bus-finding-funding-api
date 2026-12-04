package uk.gov.business.fundingdata.service

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import uk.gov.business.fundingdata.constants.FundingType
import uk.gov.business.fundingdata.dto.Scheme
import uk.gov.business.fundingdata.dto.SchemeList
import uk.gov.business.fundingdata.jpa.repository.SchemeRepository

@Service
@Transactional(readOnly = true)
class SchemeService(
  private val schemeRepository: SchemeRepository,
) {
  /**
   * Lists the schemes that match the filters. A filter with no values matches every scheme.
   */
  fun getSchemes(
    types: List<String> = emptyList(),
    sectors: List<String> = emptyList(),
    purposes: List<String> = emptyList(),
  ): SchemeList {
    val unknownTypes = types.filterNot { it in FundingType.codes }
    if (unknownTypes.isNotEmpty()) throw InvalidTypeException(unknownTypes)

    val rows = schemeRepository.findAll(types, sectors, purposes)
    return SchemeList(example = rows.any { it.example }, count = rows.size, schemes = rows.map { it.scheme })
  }

  fun getScheme(id: String): Scheme = schemeRepository.findById(id) ?: throw SchemeNotFoundException(id)
}

class SchemeNotFoundException(
  id: String,
) : RuntimeException("There is no scheme with the identifier $id")

class InvalidTypeException(
  unknownTypes: List<String>,
) : RuntimeException(
  "type must be one of ${FundingType.codes.joinToString(", ")}. Not recognised: ${unknownTypes.joinToString(", ")}",
)

class UnknownFilterException(
  filters: List<String>,
  unknown: List<String>,
) : RuntimeException("Filter by ${filters.joinToString(", ")}. Not recognised: ${unknown.joinToString(", ")}")
