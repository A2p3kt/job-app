-- V3: record when each application kit was created, for the per-user daily generation quota.
alter table application_kits add column created_at timestamp(6);

-- Existing kits: best available approximation is their last update time.
update application_kits set created_at = coalesce(updated_at, current_timestamp);

alter table application_kits alter column created_at set not null;

-- Supports the quota query (user_id, created_at > ?) and per-user kit listings.
create index application_kits_user_created_idx on application_kits (user_id, created_at);
