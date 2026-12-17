-- Lets a change made through the API be recorded without the person who made it. While the API runs on Heroku, it does
-- not record who made each change, because Heroku is not approved to hold staff email addresses (RECORD_WHO_MADE_CHANGES,
-- Jira FF-266). When that setting is on, the API itself refuses a change that does not name a person, as it did before.
-- The client and the token that made a change are still always needed.

alter table scheme_changes
  drop constraint scheme_changes_made_by,
  add constraint scheme_changes_made_by check (
    change = 'loaded' or (service is not null and token_id is not null)
  );
