-- Flyway runs this before each migration, in the same transaction. Schemes can be read while a migration runs, but not
-- changed: a change made from what a scheme said before could otherwise be saved in the middle. See afterEachMigrate.sql.
do $$
begin
  -- It is not there until V1.
  if to_regclass('schemes') is not null then
    lock table schemes in exclusive mode;
  end if;
end
$$;
