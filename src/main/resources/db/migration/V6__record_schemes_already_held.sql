-- Gives each scheme that did not come through the API a first record in scheme_changes, so that every
-- scheme has a history.

-- Records each scheme whose last record is not what is held now, or that has no record, as 'loaded'. Gives
-- the number recorded. scripts/copy-schemes.sh calls it too, because a copy can add and change schemes.
--
-- It builds a scheme as SchemeRepository does. SchemeHistoryTest fails if the two differ: when the published
-- format changes, replace this function in a new migration. Drop it once nothing loads schemes except the API.
create function record_loaded_schemes() returns integer
language sql
-- The copy clears the search path before it calls this.
set search_path from current
as $$
  -- One call at a time, so that two cannot record the same version. It also waits for a scheme that is being
  -- added, and the next statement then sees it. Schemes can still be read.
  lock table schemes in exclusive mode;

  with held as (
    select
      s.id,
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
          'countries', (
            select json_agg(a.name order by a.name) from scheme_areas sa join areas a on a.code = sa.area_code
            where sa.scheme_id = s.id and a.level = 'country'
          ),
          'regions', (
            select json_agg(a.name order by a.name) from scheme_areas sa join areas a on a.code = sa.area_code
            where sa.scheme_id = s.id and a.level = 'region'
          ),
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
      )) as scheme,
      s.source_type,
      s.checked_by
    from schemes s
    left join loan_details l on l.scheme_id = s.id
    left join grant_details g on g.scheme_id = s.id
    left join equity_details e on e.scheme_id = s.id
  ),
  recorded as (
    insert into scheme_changes (scheme_id, change, scheme, source_type, checked_by)
    select held.id, 'loaded', held.scheme, held.source_type, held.checked_by
    from held
    left join lateral (
      select scheme, source_type, checked_by from scheme_changes
      where scheme_id = held.id
      order by id desc
      limit 1
    ) as latest on true
    -- jsonb, to compare what the two say and not how they are written
    where (latest.scheme::jsonb, latest.source_type, latest.checked_by)
      is distinct from (held.scheme::jsonb, held.source_type, held.checked_by)
    order by held.id
    returning 1
  )
  select count(*)::integer from recorded
$$;

select record_loaded_schemes();
