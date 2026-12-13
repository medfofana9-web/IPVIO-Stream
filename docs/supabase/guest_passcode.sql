-- Guest passcode for FOF TV. Apply after accounts.sql and guest_access.sql. Adds tables and functions only;
-- existing data is untouched. Guests never get a Supabase session: the passcode only opens the public catalog
-- and the external players in the apps. Owner data stays behind fof_verified_owner().
begin;

create table if not exists public.fof_guest_pass (
  id int primary key default 1 check (id = 1),
  hash text not null,
  version int not null default 1,
  updated_at timestamptz not null default now()
);
alter table public.fof_guest_pass enable row level security;
revoke all on public.fof_guest_pass from anon, authenticated;

-- Failed attempts, for the lockout. No IPs or codes are stored.
create table if not exists public.fof_guest_fails (at timestamptz not null default now());
alter table public.fof_guest_fails enable row level security;
revoke all on public.fof_guest_fails from anon, authenticated;

-- Returns the passcode version when the code is right, 0 when wrong, -1 while locked (20 misses in 10 minutes).
create or replace function public.fof_guest_check(p_code text) returns int
language plpgsql volatile security definer set search_path = public, extensions as $$
declare r public.fof_guest_pass;
begin
  delete from fof_guest_fails where at < now() - interval '10 minutes';
  if (select count(*) from fof_guest_fails) >= 20 then return -1; end if;
  select * into r from fof_guest_pass where id = 1;
  if r.hash is not null and length(coalesce(p_code, '')) between 4 and 64 and r.hash = crypt(p_code, r.hash) then
    return r.version;
  end if;
  insert into fof_guest_fails default values;
  return 0;
end $$;
revoke all on function public.fof_guest_check(text) from public;
grant execute on function public.fof_guest_check(text) to anon, authenticated;

-- Is a saved guest still valid? Changing the passcode bumps the version and signs every guest out.
create or replace function public.fof_guest_version() returns int
language sql stable security definer set search_path = public as $$
  select coalesce((select version from fof_guest_pass where id = 1), 0)
$$;
revoke all on function public.fof_guest_version() from public;
grant execute on function public.fof_guest_version() to anon, authenticated;

-- Only the verified owner sets or changes the passcode.
create or replace function public.fof_guest_set(p_code text) returns int
language plpgsql volatile security definer set search_path = public, extensions as $$
declare v int;
begin
  if not (public.fof_ok() and public.fof_verified_owner()) then raise exception 'not allowed'; end if;
  if length(coalesce(p_code, '')) not between 4 and 64 then raise exception 'Use 4 to 64 characters'; end if;
  insert into fof_guest_pass (id, hash, version, updated_at) values (1, crypt(p_code, gen_salt('bf', 8)), 1, now())
  on conflict (id) do update set hash = excluded.hash, version = fof_guest_pass.version + 1, updated_at = now()
  returning version into v;
  delete from fof_guest_fails;
  return v;
end $$;
revoke all on function public.fof_guest_set(text) from public;
grant execute on function public.fof_guest_set(text) to authenticated;
revoke execute on function public.fof_guest_set(text) from anon;   -- Supabase grants new functions to anon by default

commit;
