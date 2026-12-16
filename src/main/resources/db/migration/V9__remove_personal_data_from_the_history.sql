-- Lets the API remove personal data from the history after a set time: the work email address of the person who made
-- each change, and the name of whoever last checked the scheme. The rest of the record is kept.

alter table scheme_changes
  -- When they were removed. Empty until then.
  add column personal_data_removed_at timestamptz,
  add constraint scheme_changes_personal_data_removed
    check (personal_data_removed_at is null or (person is null and checked_by is null)),
  -- As before, every change made through the API must name a person, unless the name has since been removed.
  drop constraint scheme_changes_check,
  add constraint scheme_changes_made_by check (
    change = 'loaded'
    or (service is not null and token_id is not null and (person is not null or personal_data_removed_at is not null))
  );

-- The same as in V6, apart from how it compares checked_by.
create or replace function record_loaded_schemes() returns integer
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
      select scheme, source_type, checked_by, personal_data_removed_at from scheme_changes
      where scheme_id = held.id
      order by id desc
      limit 1
    ) as latest on true
    -- jsonb, to compare what the two say and not how they are written
    where (latest.scheme::jsonb, latest.source_type)
        is distinct from (held.scheme::jsonb, held.source_type)
      -- Once it has been removed from the record, its absence is not a change. Without this, the next migration would
      -- give the scheme a new version and put the name back in the history.
      or (latest.personal_data_removed_at is null and latest.checked_by is distinct from held.checked_by)
    order by held.id
    returning 1
  )
  select count(*)::integer from recorded
$$;
