-- Guest profiles for FOF TV (13 Dec 2026). Apply after guest_passcode.sql. Adds tables and functions only.
-- One passcode per person: the passcode says who the guest is. Guests still get no Supabase account; they hold a
-- random session token that only opens their own guest data (Continue Watching, followed teams) and the owner's picks.
-- The shared passcode from guest_passcode.sql becomes the guest "Family".
begin;

create table if not exists public.fof_guests (
  id uuid primary key default gen_random_uuid(),
  name text not null check (length(btrim(name)) between 1 and 40),
  hash text not null,
  created_at timestamptz not null default now()
);
create table if not exists public.fof_guest_sessions (
  token_hash text primary key,
  guest_id uuid not null references public.fof_guests(id) on delete cascade,
  created_at timestamptz not null default now()
);
create table if not exists public.fof_guest_data (
  guest_id uuid primary key references public.fof_guests(id) on delete cascade,
  data jsonb not null default '{}'::jsonb,
  updated_at timestamptz not null default now()
);
create table if not exists public.fof_guest_picks (
  item_id text primary key check (item_id ~ '^tt[0-9]{1,12}$'),
  type text not null check (type in ('movie', 'series')),
  name text not null default '',
  added_at timestamptz not null default now()
);
alter table public.fof_guests enable row level security;
alter table public.fof_guest_sessions enable row level security;
alter table public.fof_guest_data enable row level security;
alter table public.fof_guest_picks enable row level security;
revoke all on public.fof_guests, public.fof_guest_sessions, public.fof_guest_data, public.fof_guest_picks from anon, authenticated;

-- The shared passcode becomes the guest "Family" (once)
insert into public.fof_guests (name, hash)
select 'Family', p.hash from public.fof_guest_pass p
where p.id = 1 and not exists (select 1 from public.fof_guests);

-- Which guest does this session token belong to?
create or replace function public.fof_guest_of(p_token text) returns uuid
language sql stable security definer set search_path = public, extensions as $$
  select s.guest_id from fof_guest_sessions s
  where s.token_hash = encode(digest(coalesce(p_token, ''), 'sha256'), 'hex')
$$;
revoke all on function public.fof_guest_of(text) from public, anon, authenticated;

-- Enter with a passcode: returns {id, name, token}, or {error: 'wrong' | 'locked'}
create or replace function public.fof_guest_enter(p_code text) returns jsonb
language plpgsql volatile security definer set search_path = public, extensions as $$
declare g public.fof_guests; t text;
begin
  delete from fof_guest_fails where at < now() - interval '10 minutes';
  if (select count(*) from fof_guest_fails) >= 20 then return jsonb_build_object('error', 'locked'); end if;
  if length(coalesce(p_code, '')) between 4 and 64 then
    select * into g from fof_guests where hash = crypt(p_code, hash) limit 1;
  end if;
  if g.id is null then insert into fof_guest_fails default values; return jsonb_build_object('error', 'wrong'); end if;
  t := encode(gen_random_bytes(32), 'hex');
  insert into fof_guest_sessions (token_hash, guest_id) values (encode(digest(t, 'sha256'), 'hex'), g.id);
  return jsonb_build_object('id', g.id, 'name', g.name, 'token', t);
end $$;

-- Is the session still good? Returns {id, name} or null (guest removed or passcode changed)
create or replace function public.fof_guest_me(p_token text) returns jsonb
language sql stable security definer set search_path = public, extensions as $$
  select jsonb_build_object('id', g.id, 'name', g.name) from fof_guests g where g.id = public.fof_guest_of(p_token)
$$;

create or replace function public.fof_guest_get(p_token text) returns jsonb
language sql stable security definer set search_path = public, extensions as $$
  select coalesce((select d.data from fof_guest_data d where d.guest_id = public.fof_guest_of(p_token)), '{}'::jsonb)
$$;

create or replace function public.fof_guest_put(p_token text, p_data jsonb) returns boolean
language plpgsql volatile security definer set search_path = public, extensions as $$
declare gid uuid := public.fof_guest_of(p_token);
begin
  if gid is null or p_data is null or jsonb_typeof(p_data) <> 'object' or length(p_data::text) > 200000 then return false; end if;
  insert into fof_guest_data (guest_id, data, updated_at) values (gid, p_data, now())
  on conflict (guest_id) do update set data = excluded.data, updated_at = now();
  return true;
end $$;

-- The owner's picks, shown to guests as "Picked by Med"
create or replace function public.fof_picks() returns jsonb
language sql stable security definer set search_path = public as $$
  select coalesce(jsonb_agg(jsonb_build_object('id', item_id, 'type', type, 'name', name) order by added_at desc), '[]'::jsonb) from fof_guest_picks
$$;

-- Owner only: guests and picks
create or replace function public.fof_guests_list() returns jsonb
language plpgsql stable security definer set search_path = public as $$
begin
  if not (public.fof_ok() and public.fof_verified_owner()) then raise exception 'not allowed'; end if;
  return coalesce((select jsonb_agg(jsonb_build_object('id', id, 'name', name, 'created_at', created_at) order by created_at) from fof_guests), '[]'::jsonb);
end $$;

create or replace function public.fof_guest_add(p_name text, p_code text) returns uuid
language plpgsql volatile security definer set search_path = public, extensions as $$
declare gid uuid;
begin
  if not (public.fof_ok() and public.fof_verified_owner()) then raise exception 'not allowed'; end if;
  if length(btrim(coalesce(p_name, ''))) not between 1 and 40 then raise exception 'Use a name of 1 to 40 characters'; end if;
  if length(coalesce(p_code, '')) not between 4 and 64 then raise exception 'Use 4 to 64 characters'; end if;
  if exists (select 1 from fof_guests where hash = crypt(p_code, hash)) then raise exception 'Another guest already has that passcode'; end if;
  insert into fof_guests (name, hash) values (btrim(p_name), crypt(p_code, gen_salt('bf', 8))) returning id into gid;
  return gid;
end $$;

-- Removing a guest signs them out everywhere (their sessions and data go with them)
create or replace function public.fof_guest_remove(p_id uuid) returns boolean
language plpgsql volatile security definer set search_path = public as $$
begin
  if not (public.fof_ok() and public.fof_verified_owner()) then raise exception 'not allowed'; end if;
  delete from fof_guests where id = p_id;
  return found;
end $$;

create or replace function public.fof_pick_toggle(p_id text, p_type text, p_name text) returns boolean
language plpgsql volatile security definer set search_path = public as $$
begin
  if not (public.fof_ok() and public.fof_verified_owner()) then raise exception 'not allowed'; end if;
  if exists (select 1 from fof_guest_picks where item_id = p_id) then delete from fof_guest_picks where item_id = p_id; return false; end if;
  insert into fof_guest_picks (item_id, type, name) values (p_id, p_type, left(coalesce(p_name, ''), 200));
  return true;
end $$;

-- Guests (no account) call these with their token; the owner functions are for the signed-in owner only
revoke all on function public.fof_guest_enter(text), public.fof_guest_me(text), public.fof_guest_get(text), public.fof_guest_put(text, jsonb), public.fof_picks(),
  public.fof_guests_list(), public.fof_guest_add(text, text), public.fof_guest_remove(uuid), public.fof_pick_toggle(text, text, text) from public, anon, authenticated;
grant execute on function public.fof_guest_enter(text), public.fof_guest_me(text), public.fof_guest_get(text), public.fof_guest_put(text, jsonb), public.fof_picks() to anon, authenticated;
grant execute on function public.fof_guests_list(), public.fof_guest_add(text, text), public.fof_guest_remove(uuid), public.fof_pick_toggle(text, text, text) to authenticated;

commit;
