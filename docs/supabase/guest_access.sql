-- Apply after accounts.sql and schema.sql. Keep existing user data intact.
begin;
create or replace function public.fof_verified_owner() returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (
    select 1 from auth.users u where u.id = auth.uid()
      and u.email_confirmed_at is not null and u.deleted_at is null
      and encode(sha256(convert_to(lower(btrim(u.email)), 'UTF8')), 'hex')
        = 'bf4c92a18f28137597584034194d02a9fcdf63417a08b209fbf03aced64e79f3'
  )
$$;
revoke all on function public.fof_verified_owner() from public;
grant execute on function public.fof_verified_owner() to authenticated;
create or replace function public.fof_ok() returns boolean
language sql stable security definer set search_path = public as $$
  select public.fof_verified_owner() and not exists (
    select 1 from public.fof_revoked_sessions r where r.session_id = public.fof_session()
  )
$$;
-- Restrictive policies also apply to the existing FOR ALL policy.
drop policy if exists cfg_verified_owner on public.household_config;
create policy cfg_verified_owner on public.household_config as restrictive for all to authenticated
  using (public.fof_ok() and public.i_am_owner(household_id))
  with check (public.fof_ok() and public.i_am_owner(household_id));
commit;
