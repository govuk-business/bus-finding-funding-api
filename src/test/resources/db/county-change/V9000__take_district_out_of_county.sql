-- For SchemeHistoryTest only: a migration that changes a county and no scheme.
delete from county_districts where county_code = 'E10000003' and district_code = 'E07000008';
