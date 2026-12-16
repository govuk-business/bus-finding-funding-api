-- The set of changes that a change to a scheme was saved in. Null for a change that was made on its own.
alter table scheme_changes add column change_set_id uuid;
