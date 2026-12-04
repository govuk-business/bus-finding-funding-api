package uk.gov.business.fundingdata.constants

/**
 * The types of funding. The same list is held in the `funding_types` table, and a test checks the two match.
 */
enum class FundingType(
  val code: String,
  val description: String,
) {
  LOAN("loan", "Loan"),
  GRANT("grant", "Grant"),
  EQUITY("equity", "Equity investment"),
  ;

  companion object {
    val codes: List<String> = entries.map { it.code }
  }
}
