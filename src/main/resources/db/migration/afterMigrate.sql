-- Flyway runs this at the end of every release step, whether or not there was a new migration.
--
-- A migration can change what a scheme says without changing the scheme: a scheme for a county is published as the
-- districts in that county, which are in a table of their own. The scheme then needs a new version. Without one, a
-- person who read it before could send it back and undo the change without knowing.
do $$
begin
  -- It is not there until V6.
  if to_regproc('record_loaded_schemes') is not null then
    perform record_loaded_schemes();
  end if;
end
$$;
