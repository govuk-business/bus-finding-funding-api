-- Where each scheme came from: the kind of source, and the source's own reference for it. It is set when the
-- scheme is added and does not change. It stops an update from one source changing schemes that came from
-- another. It is not source_type, which says how a scheme was found.

-- The default gives the origin of every scheme already held, and of every scheme that scripts/copy-schemes.sh
-- loads: they all come from the One Platform workbook. It also lets the version of the API before this one add
-- a scheme. The API always says where a scheme came from.
-- Drop the defaults once nothing loads schemes except the API.
alter table schemes
  add column origin_kind text not null default 'workbook'
    check (origin_kind in ('workbook', 'validator', 'entered-by-hand')),
  add column origin_reference text default 'one-platform-workbook'
    check (origin_reference <> '' and char_length(origin_reference) <= 500),
  -- A scheme that was typed in has no source to refer to. Any other kind must have one.
  add constraint schemes_origin check ((origin_kind = 'entered-by-hand') = (origin_reference is null));

-- The time a change was recorded, not the time its transaction began. A change can wait for another to finish,
-- and would otherwise seem to have been made first.
alter table scheme_changes alter column changed_at set default clock_timestamp();
