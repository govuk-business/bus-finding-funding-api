-- The last day each scheme's page was read by a service and had not changed since the time before.
--
-- It is kept apart from the scheme, so that recording it is not a change to the scheme: it adds no version to the
-- history, and does not stop a person who is changing the scheme at the time. The history leaves it out. So does
-- record_loaded_schemes, which must go on leaving it out, or each migration would add a version to every scheme.
create table scheme_pages_unchanged (
  scheme_id text primary key references schemes (id) on update cascade on delete cascade,
  -- The page that was read. Once the scheme has another page, this says nothing about it and is not published.
  url text not null check (url <> ''),
  unchanged_on date not null,
  recorded_at timestamptz not null default clock_timestamp(),
  -- The client and the token that recorded it, as for a change to a scheme
  service text not null check (service <> ''),
  token_id text not null check (token_id <> '')
);
