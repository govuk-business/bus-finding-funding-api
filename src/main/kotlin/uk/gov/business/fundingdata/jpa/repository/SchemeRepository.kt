package uk.gov.business.fundingdata.jpa.repository

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.ObjectReader
import tools.jackson.databind.json.JsonMapper
import uk.gov.business.fundingdata.dto.Scheme

/**
 * Reads the funding schemes from the database, in the format the API publishes.
 *
 * The database builds each scheme as JSON, with the same SQL as the TypeScript API this replaces, so the two
 * publish the same thing.
 *
 * Reads stay here when endpoints that change data are added. Those will use database mapping classes, but
 * a scheme is spread over many tables, and this reads it in one query.
 */
@Repository
class SchemeRepository(
  private val jdbcClient: JdbcClient,
  jsonMapper: JsonMapper,
) {
  // Fails if the database sends a property the published format does not have, so nothing is dropped unnoticed.
  private val schemeReader: ObjectReader =
    jsonMapper.readerFor(Scheme::class.java).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

  fun findAll(
    types: List<String>,
    sectors: List<String>,
    purposes: List<String>,
  ): List<SchemeRow> = jdbcClient.sql(LIST_SQL)
    .param("types", types.toTypedArray())
    .param("sectors", sectors.toTypedArray())
    .param("purposes", purposes.toTypedArray())
    .query { rs, _ -> SchemeRow(schemeReader.readValue(rs.getString("scheme")), rs.getBoolean("example")) }
    .list()

  fun findById(id: String): Scheme? = jdbcClient.sql(GET_SQL)
    .param("id", id)
    .query { rs, _ -> schemeReader.readValue<Scheme>(rs.getString("scheme")) }
    .optional()
    .orElse(null)

  private companion object {
    fun areaNames(level: String) = """
      select json_agg(a.name order by a.name) from scheme_areas sa join areas a on a.code = sa.area_code
      where sa.scheme_id = s.id and a.level = '$level'"""

    // Builds one scheme as JSON. Fields with no value are left out.
    val SCHEME_JSON = """
      json_strip_nulls(json_build_object(
        'id', s.id,
        'type', s.type,
        'name', s.name,
        'provider', s.provider,
        'summary', s.summary,
        'whoCanApply', s.who_can_apply,
        'url', s.url,
        'applicationUrl', s.application_url,
        'status', s.status,
        'statusCheckedOn', s.status_checked_on,
        'replacedBy', s.replaced_by,
        'nextRound', s.next_round,
        'checkedOn', s.checked_on,
        'reviewBy', s.review_by,
        'areas', case when exists (select 1 from scheme_areas where scheme_id = s.id) then json_build_object(
          'countries', (${areaNames("country")}),
          'regions', (${areaNames("region")}),
          -- A county is published as the districts in it.
          'localAuthorities', (
            select json_agg(code order by code) from (
              select sa.area_code as code from scheme_areas sa join areas a on a.code = sa.area_code
              where sa.scheme_id = s.id and a.level = 'local-authority'
              union
              select cd.district_code from scheme_areas sa join county_districts cd on cd.county_code = sa.area_code
              where sa.scheme_id = s.id
            ) as codes
          )
        ) end,
        'amount', case when s.amount_min is not null or s.amount_max is not null
          then json_build_object('min', s.amount_min, 'max', s.amount_max) end,
        'sectors', (select json_agg(sector order by sector) from scheme_sectors where scheme_id = s.id),
        'purposes', (select json_agg(purpose order by purpose) from scheme_purposes where scheme_id = s.id),
        'businessStages', (select json_agg(business_stage order by business_stage) from scheme_business_stages where scheme_id = s.id),
        'legalStructures', (select json_agg(legal_structure order by legal_structure) from scheme_legal_structures where scheme_id = s.id),
        'spendTypes', (select json_agg(spend_type order by spend_type) from scheme_spend_types where scheme_id = s.id),
        'closesOn', s.closes_on,
        'supportSpeed', s.support_speed,
        'decisionTime', s.decision_time,
        'matchFundingRequired', s.match_funding_required,
        'matchFundingPercent', s.match_funding_percent,
        'premisesRequired', s.premises_required,
        'premisesTenure', s.premises_tenure,
        'interestRate', l.interest_rate,
        'repaymentTerm', l.repayment_term,
        'fees', l.fees,
        'contribution', g.contribution,
        'paidInArrears', g.paid_in_arrears,
        'subsidyControlApplies', g.subsidy_control_applies,
        'investmentType', e.investment_type,
        'ownershipExchangeRequired', e.ownership_exchange_required,
        'followOnInvestmentAvailable', e.follow_on_investment_available,
        'eligibility', coalesce((select json_agg(criterion order by position) from scheme_eligibility where scheme_id = s.id), '[]')
      ))"""

    const val FROM_SCHEMES = """
      from schemes s
      left join loan_details l on l.scheme_id = s.id
      left join grant_details g on g.scheme_id = s.id
      left join equity_details e on e.scheme_id = s.id"""

    // A scheme matches a filter if it has any of the values, or if its list is empty because it is open to all.
    fun matchesAny(
      table: String,
      column: String,
      param: String,
    ) = """(
      cardinality(cast(:$param as text[])) = 0
      or not exists (select 1 from $table where scheme_id = s.id)
      or exists (select 1 from $table where scheme_id = s.id and $column = any(cast(:$param as text[])))
    )"""

    val LIST_SQL = """
      select $SCHEME_JSON as scheme, s.example
      $FROM_SCHEMES
      where (cardinality(cast(:types as text[])) = 0 or s.type = any(cast(:types as text[])))
        and ${matchesAny("scheme_sectors", "sector", "sectors")}
        and ${matchesAny("scheme_purposes", "purpose", "purposes")}
      order by s.name, s.id"""

    val GET_SQL = """
      select $SCHEME_JSON as scheme
      $FROM_SCHEMES
      where s.id = :id"""
  }
}

/** A scheme, and whether it is made up for testing. */
data class SchemeRow(
  val scheme: Scheme,
  val example: Boolean,
)
