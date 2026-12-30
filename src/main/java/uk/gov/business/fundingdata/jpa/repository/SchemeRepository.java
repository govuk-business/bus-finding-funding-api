package uk.gov.business.fundingdata.jpa.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.dto.SchemeAtVersion;

/**
 * Reads the funding schemes from the database, in the format the API publishes.
 *
 * <p>The database builds each scheme as JSON, with the same SQL as the TypeScript API this replaces, so the
 * two publish the same thing.
 *
 * <p>Schemes are always read here. {@link SchemeWriter} saves them with database mapping classes, but a scheme
 * is spread over many tables, and this reads it in one query.
 */
@Repository
public class SchemeRepository {

    // Builds one scheme as JSON. Fields with no value are left out.
    private static final String SCHEME_JSON = """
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
              'pageUnchangedOn', p.unchanged_on,
              'areas', case when exists (select 1 from scheme_areas where scheme_id = s.id) then json_build_object(
                'countries', (%s),
                'regions', (%s),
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
            ))""".formatted(areaNames("country"), areaNames("region"));

    private static final String FROM_SCHEMES = """
            from schemes s
            left join loan_details l on l.scheme_id = s.id
            left join grant_details g on g.scheme_id = s.id
            left join equity_details e on e.scheme_id = s.id
            -- What is known of a page says nothing about the one that has taken its place
            left join scheme_pages_unchanged p on p.scheme_id = s.id and p.url = s.url""";

    private static final String LIST_SQL = """
            select %s as scheme, s.example
            %s
            where (cardinality(cast(:types as text[])) = 0 or s.type = any(cast(:types as text[])))
              and %s
              and %s
            order by s.name, s.id""".formatted(
                    SCHEME_JSON,
                    FROM_SCHEMES,
                    matchesAny("scheme_sectors", "sector", "sectors"),
                    matchesAny("scheme_purposes", "purpose", "purposes"));

    // A version's number is its place in the scheme's history, so the newest is how many there are.
    private static final String GET_SQL = """
            select %s as scheme,
              (select count(*) from scheme_changes c where c.scheme_id = s.id) as version
            %s
            where s.id = any(cast(:ids as text[]))""".formatted(SCHEME_JSON, FROM_SCHEMES);

    private final JdbcClient jdbcClient;
    private final ObjectReader schemeReader;

    public SchemeRepository(JdbcClient jdbcClient, JsonMapper jsonMapper) {
        this.jdbcClient = jdbcClient;
        // Fails if the database sends a property the published format does not have, so nothing is dropped
        // unnoticed.
        this.schemeReader = jsonMapper.readerFor(Scheme.class).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    /** The schemes that match every filter, in name order. An empty filter matches every scheme. */
    public List<SchemeRow> findAll(List<String> types, List<String> sectors, List<String> purposes) {
        return jdbcClient
                .sql(LIST_SQL)
                .param("types", types.toArray(String[]::new))
                .param("sectors", sectors.toArray(String[]::new))
                .param("purposes", purposes.toArray(String[]::new))
                .query((rs, _) -> new SchemeRow(readScheme(rs.getString("scheme")), rs.getBoolean("example")))
                .list();
    }

    public Optional<SchemeAtVersion> findById(String id) {
        return findByIds(List.of(id)).stream().findFirst();
    }

    /** The schemes with these identifiers, in any order. One that is not held is left out. */
    public List<SchemeAtVersion> findByIds(Collection<String> ids) {
        return jdbcClient
                .sql(GET_SQL)
                .param("ids", ids.toArray(String[]::new))
                .query((rs, _) -> new SchemeAtVersion(readScheme(rs.getString("scheme")), rs.getInt("version")))
                .list();
    }

    public boolean exists(String id) {
        return jdbcClient
                .sql("select exists (select 1 from schemes where id = :id)")
                .param("id", id)
                .query(Boolean.class)
                .single();
    }

    /** Which of these identifiers are those of schemes that are held. */
    public Set<String> findHeld(Collection<String> ids) {
        return jdbcClient
                .sql("select id from schemes where id = any(cast(:ids as text[]))")
                .param("ids", ids.toArray(String[]::new))
                .query(String.class)
                .set();
    }

    private Scheme readScheme(String json) {
        return schemeReader.readValue(json);
    }

    // The names of a scheme's areas at one level: its countries, or its regions.
    private static String areaNames(String level) {
        return """
                select json_agg(a.name order by a.name) from scheme_areas sa join areas a on a.code = sa.area_code
                where sa.scheme_id = s.id and a.level = '%s'""".formatted(level);
    }

    // A scheme matches a filter if it has any of the values, or if its list is empty because it is open to
    // all.
    private static String matchesAny(String table, String column, String param) {
        return """
                (
                  cardinality(cast(:%3$s as text[])) = 0
                  or not exists (select 1 from %1$s where scheme_id = s.id)
                  or exists (select 1 from %1$s where scheme_id = s.id and %2$s = any(cast(:%3$s as text[])))
                )""".formatted(table, column, param);
    }
}
