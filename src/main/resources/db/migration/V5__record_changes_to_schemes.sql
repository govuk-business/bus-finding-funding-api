-- A record of each change made to a scheme through the API: what the scheme said afterwards, who changed it
-- and when. Rows are only ever added.

create table scheme_changes (
  id bigint generated always as identity primary key,
  -- Not a foreign key. The record of a change must outlive the scheme's row, which scripts/copy-schemes.sh
  -- deletes and loads again.
  scheme_id text not null check (scheme_id <> ''),
  change text not null check (change in ('loaded', 'added', 'changed', 'closed')),
  changed_at timestamptz not null default now(),
  -- The client the token was issued to, the token's own identifier, and the work email address of the person
  -- who was signed in to that client.
  service text check (service <> ''),
  token_id text check (token_id <> ''),
  person text check (person <> ''),
  -- The scheme as published after the change. Plain json, which keeps the text exactly as it was written.
  scheme json not null,
  -- What is held about the scheme but not published.
  source_type text,
  checked_by text check (checked_by <> ''),
  -- Only a scheme that was here before changes were recorded has nobody to name.
  check (change = 'loaded' or (service is not null and token_id is not null and person is not null))
);

create index scheme_changes_scheme on scheme_changes (scheme_id, id);
