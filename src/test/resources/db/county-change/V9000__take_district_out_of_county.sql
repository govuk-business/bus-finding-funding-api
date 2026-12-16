-- For SchemeHistoryTest only: a migration that changes a county and no scheme, and then waits until the test lets it end.
delete from county_districts where county_code = 'E10000003' and district_code = 'E07000008';
select pg_advisory_xact_lock(9000);
