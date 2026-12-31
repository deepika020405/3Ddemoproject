-- Run this entire script in Supabase Dashboard -> SQL Editor.
-- Creates device-limit security tables and the RPC used by the Android app.

create extension if not exists pgcrypto;

create table if not exists public.user_devices (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references auth.users (id) on delete cascade,
    email text not null,
    device_id text not null,
    device_name text not null,
    is_primary boolean not null default false,
    created_at timestamptz not null default now(),
    last_seen_at timestamptz not null default now(),
    unique (user_id, device_id)
);

alter table public.user_devices
    add column if not exists is_primary boolean not null default false;

-- Ensure existing accounts have their oldest registered phone marked as primary.
with first_device_per_user as (
    select distinct on (user_id) id
    from public.user_devices
    order by user_id, created_at asc, id asc
)
update public.user_devices d
set is_primary = true
from first_device_per_user f
where d.id = f.id
  and not exists (
      select 1
      from public.user_devices existing_primary
      where existing_primary.user_id = d.user_id
        and existing_primary.is_primary = true
  );

create table if not exists public.login_events (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references auth.users (id) on delete cascade,
    email text not null,
    device_id text not null,
    device_name text not null,
    event_type text not null check (event_type in ('signup', 'login', 'blocked_device_limit')),
    created_at timestamptz not null default now()
);

alter table public.user_devices enable row level security;
alter table public.login_events enable row level security;

-- Users can read their own registered phones, but cannot bypass the 3-device limit
-- or primary-phone lock directly; registration and removals go through the RPCs below.
drop policy if exists "Users can view own devices" on public.user_devices;
create policy "Users can view own devices"
    on public.user_devices
    for select
    to authenticated
    using (auth.uid() = user_id);

drop policy if exists "Users can remove own devices" on public.user_devices;

drop policy if exists "Users can view own login events" on public.login_events;
create policy "Users can view own login events"
    on public.login_events
    for select
    to authenticated
    using (auth.uid() = user_id);

create or replace function public.register_device_for_user(
    p_device_id text,
    p_device_name text,
    p_event_type text default 'login'
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user_id uuid := auth.uid();
    v_email text;
    v_existing_id uuid;
    v_existing_is_primary boolean := false;
    v_has_primary boolean := false;
    v_device_count integer;
    v_max_devices constant integer := 3;
    v_clean_event text;
begin
    if v_user_id is null then
        raise exception 'Not authenticated';
    end if;

    if p_device_id is null or length(trim(p_device_id)) = 0 then
        raise exception 'Device ID is required';
    end if;

    select email into v_email
    from auth.users
    where id = v_user_id;

    v_email := coalesce(v_email, '');
    v_clean_event := case
        when p_event_type in ('signup', 'login') then p_event_type
        else 'login'
    end;

    -- Prevent two phones from racing past the 3-device cap at the same time.
    perform pg_advisory_xact_lock(hashtext(v_user_id::text));

    select id, is_primary into v_existing_id, v_existing_is_primary
    from public.user_devices
    where user_id = v_user_id
      and device_id = trim(p_device_id);

    if v_existing_id is not null then
        update public.user_devices
        set last_seen_at = now(),
            device_name = coalesce(nullif(trim(p_device_name), ''), device_name),
            email = v_email
        where id = v_existing_id;

        if p_event_type in ('signup', 'login') then
            insert into public.login_events (user_id, email, device_id, device_name, event_type)
            values (
                v_user_id,
                v_email,
                trim(p_device_id),
                coalesce(nullif(trim(p_device_name), ''), 'Android Device'),
                v_clean_event
            );
        end if;

        select count(*) into v_device_count
        from public.user_devices
        where user_id = v_user_id;

        return jsonb_build_object(
            'allowed', true,
            'device_count', v_device_count,
            'max_devices', v_max_devices,
            'is_primary', v_existing_is_primary,
            'reason', 'existing_device'
        );
    end if;

    select count(*) into v_device_count
    from public.user_devices
    where user_id = v_user_id;

    if p_event_type = 'session_resume' then
        return jsonb_build_object(
            'allowed', false,
            'device_count', v_device_count,
            'max_devices', v_max_devices,
            'reason', 'device_removed'
        );
    end if;

    if v_device_count >= v_max_devices then
        insert into public.login_events (user_id, email, device_id, device_name, event_type)
        values (
            v_user_id,
            v_email,
            trim(p_device_id),
            coalesce(nullif(trim(p_device_name), ''), 'Android Device'),
            'blocked_device_limit'
        );

        return jsonb_build_object(
            'allowed', false,
            'device_count', v_device_count,
            'max_devices', v_max_devices,
            'reason', 'device_limit_reached'
        );
    end if;

    select exists (
        select 1
        from public.user_devices
        where user_id = v_user_id
          and is_primary = true
    ) into v_has_primary;

    insert into public.user_devices (user_id, email, device_id, device_name, is_primary)
    values (
        v_user_id,
        v_email,
        trim(p_device_id),
        coalesce(nullif(trim(p_device_name), ''), 'Android Device'),
        not v_has_primary
    );

    insert into public.login_events (user_id, email, device_id, device_name, event_type)
    values (
        v_user_id,
        v_email,
        trim(p_device_id),
        coalesce(nullif(trim(p_device_name), ''), 'Android Device'),
        v_clean_event
    );

    return jsonb_build_object(
        'allowed', true,
        'device_count', v_device_count + 1,
        'max_devices', v_max_devices,
        'is_primary', not v_has_primary,
        'reason', 'registered'
    );
end;
$$;

create or replace function public.remove_device_for_user(
    p_caller_device_id text,
    p_target_row_id uuid
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user_id uuid := auth.uid();
    v_caller_is_primary boolean := false;
    v_target_is_primary boolean;
begin
    if v_user_id is null then
        raise exception 'Not authenticated';
    end if;

    if p_caller_device_id is null or length(trim(p_caller_device_id)) = 0 then
        raise exception 'Caller device ID is required';
    end if;

    perform pg_advisory_xact_lock(hashtext(v_user_id::text));

    select is_primary into v_caller_is_primary
    from public.user_devices
    where user_id = v_user_id
      and device_id = trim(p_caller_device_id);

    if coalesce(v_caller_is_primary, false) = false then
        raise exception 'Only the primary phone can remove registered phones.';
    end if;

    select is_primary into v_target_is_primary
    from public.user_devices
    where id = p_target_row_id
      and user_id = v_user_id;

    if v_target_is_primary is null then
        raise exception 'Phone not found.';
    end if;

    if v_target_is_primary then
        raise exception 'The primary phone cannot be removed.';
    end if;

    delete from public.user_devices
    where id = p_target_row_id
      and user_id = v_user_id;

    return jsonb_build_object('removed', true);
end;
$$;

create or replace function public.sign_out_device_for_user(
    p_device_id text
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user_id uuid := auth.uid();
    v_was_primary boolean := false;
    v_next_primary_id uuid;
begin
    if v_user_id is null then
        raise exception 'Not authenticated';
    end if;

    if p_device_id is null or length(trim(p_device_id)) = 0 then
        return jsonb_build_object('removed', false);
    end if;

    perform pg_advisory_xact_lock(hashtext(v_user_id::text));

    select is_primary into v_was_primary
    from public.user_devices
    where user_id = v_user_id
      and device_id = trim(p_device_id);

    delete from public.user_devices
    where user_id = v_user_id
      and device_id = trim(p_device_id);

    -- If the primary phone signed out, promote the oldest remaining phone so the user isn't locked out.
    if coalesce(v_was_primary, false) then
        select id into v_next_primary_id
        from public.user_devices
        where user_id = v_user_id
        order by created_at asc, id asc
        limit 1;

        if v_next_primary_id is not null then
            update public.user_devices
            set is_primary = true
            where id = v_next_primary_id;
        end if;
    end if;

    return jsonb_build_object('removed', v_was_primary is not null);
end;
$$;

revoke all on function public.register_device_for_user(text, text, text) from public;
grant execute on function public.register_device_for_user(text, text, text) to authenticated;

revoke all on function public.remove_device_for_user(text, uuid) from public;
grant execute on function public.remove_device_for_user(text, uuid) to authenticated;

revoke all on function public.sign_out_device_for_user(text) from public;
grant execute on function public.sign_out_device_for_user(text) to authenticated;

grant usage on schema public to authenticated;
revoke delete on table public.user_devices from authenticated;
grant select on table public.user_devices to authenticated;
grant select on table public.login_events to authenticated;

-- =========================================================
-- Community Features: Feedback, Like/Dislike, Polls
-- =========================================================

-- FEEDBACK
create table if not exists public.wallpaper_feedback (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
    wallpaper_id text check (char_length(wallpaper_id) <= 100),
    rating smallint check (rating between 1 and 5),
    message text check (char_length(message) <= 1000),
    created_at timestamptz not null default now(),
    check (rating is not null or char_length(trim(coalesce(message, ''))) > 0)
);

alter table public.wallpaper_feedback enable row level security;

drop policy if exists "feedback insert own" on public.wallpaper_feedback;
create policy "feedback insert own"
    on public.wallpaper_feedback
    for insert
    to authenticated
    with check (user_id = auth.uid());

drop policy if exists "feedback read own" on public.wallpaper_feedback;
create policy "feedback read own"
    on public.wallpaper_feedback
    for select
    to authenticated
    using (user_id = auth.uid());

-- LIKE / DISLIKE
create table if not exists public.wallpaper_reactions (
    user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
    wallpaper_id text not null check (char_length(wallpaper_id) <= 100),
    reaction smallint not null check (reaction in (1, -1)),
    updated_at timestamptz not null default now(),
    primary key (user_id, wallpaper_id)
);

alter table public.wallpaper_reactions enable row level security;

drop policy if exists "reactions read own" on public.wallpaper_reactions;
create policy "reactions read own"
    on public.wallpaper_reactions
    for select
    to authenticated
    using (user_id = auth.uid());

drop policy if exists "reactions insert own" on public.wallpaper_reactions;
create policy "reactions insert own"
    on public.wallpaper_reactions
    for insert
    to authenticated
    with check (user_id = auth.uid());

drop policy if exists "reactions update own" on public.wallpaper_reactions;
create policy "reactions update own"
    on public.wallpaper_reactions
    for update
    to authenticated
    using (user_id = auth.uid())
    with check (user_id = auth.uid());

drop policy if exists "reactions delete own" on public.wallpaper_reactions;
create policy "reactions delete own"
    on public.wallpaper_reactions
    for delete
    to authenticated
    using (user_id = auth.uid());

create or replace function public.get_reaction_counts()
returns table (wallpaper_id text, likes bigint, dislikes bigint)
language sql
stable
security definer
set search_path = public
as $$
    select wallpaper_id,
           count(*) filter (where reaction = 1),
           count(*) filter (where reaction = -1)
    from public.wallpaper_reactions
    group by wallpaper_id;
$$;

revoke all on function public.get_reaction_counts() from public, anon;
grant execute on function public.get_reaction_counts() to authenticated;

-- POLLS
create table if not exists public.polls (
    id uuid primary key default gen_random_uuid(),
    title text not null,
    description text,
    is_active boolean not null default true,
    closes_at timestamptz,
    created_at timestamptz not null default now()
);

create table if not exists public.poll_options (
    id uuid primary key default gen_random_uuid(),
    poll_id uuid not null references public.polls (id) on delete cascade,
    label text not null,
    sort_order int not null default 0
);

create table if not exists public.poll_votes (
    poll_id uuid not null references public.polls (id) on delete cascade,
    user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
    option_id uuid not null references public.poll_options (id) on delete cascade,
    voted_at timestamptz not null default now(),
    primary key (poll_id, user_id)
);

alter table public.polls enable row level security;
alter table public.poll_options enable row level security;
alter table public.poll_votes enable row level security;

drop policy if exists "polls read active" on public.polls;
create policy "polls read active"
    on public.polls
    for select
    to authenticated
    using (is_active);

drop policy if exists "options read active" on public.poll_options;
create policy "options read active"
    on public.poll_options
    for select
    to authenticated
    using (exists (
        select 1
        from public.polls p
        where p.id = poll_id and p.is_active
    ));

drop policy if exists "votes read own" on public.poll_votes;
create policy "votes read own"
    on public.poll_votes
    for select
    to authenticated
    using (user_id = auth.uid());

-- Votes are written ONLY through cast_vote() below. There is no insert policy on purpose.

create or replace function public.cast_vote(p_poll_id uuid, p_option_id uuid)
returns void
language plpgsql
security definer
set search_path = public
as $$
begin
    if auth.uid() is null then
        raise exception 'not authenticated';
    end if;

    if not exists (
        select 1
        from public.polls p
        join public.poll_options o on o.poll_id = p.id
        where p.id = p_poll_id
          and o.id = p_option_id
          and p.is_active
          and (p.closes_at is null or p.closes_at > now())
    ) then
        raise exception 'invalid or closed poll';
    end if;

    insert into public.poll_votes (poll_id, user_id, option_id)
    values (p_poll_id, auth.uid(), p_option_id)
    on conflict (poll_id, user_id)
    do update set option_id = excluded.option_id, voted_at = now();
end;
$$;

create or replace function public.get_poll_results(p_poll_id uuid)
returns table (option_id uuid, label text, votes bigint)
language sql
stable
security definer
set search_path = public
as $$
    select o.id, o.label, count(v.user_id)
    from public.poll_options o
    left join public.poll_votes v on v.option_id = o.id
    where o.poll_id = p_poll_id
    group by o.id, o.label, o.sort_order
    order by o.sort_order;
$$;

revoke all on function public.cast_vote(uuid, uuid) from public, anon;
revoke all on function public.get_poll_results(uuid) from public, anon;
grant execute on function public.cast_vote(uuid, uuid) to authenticated;
grant execute on function public.get_poll_results(uuid) to authenticated;

-- Community table grants
revoke all on table public.wallpaper_feedback from anon;
revoke all on table public.wallpaper_reactions from anon;
revoke all on table public.polls from anon;
revoke all on table public.poll_options from anon;
revoke all on table public.poll_votes from anon;

grant select, insert on table public.wallpaper_feedback to authenticated;
grant select, insert, update, delete on table public.wallpaper_reactions to authenticated;
grant select on table public.polls to authenticated;
grant select on table public.poll_options to authenticated;
revoke insert, update, delete on table public.poll_votes from authenticated;
grant select on table public.poll_votes to authenticated;

-- Seed first poll (safe to re-run; skips if title already exists)
with p as (
    insert into public.polls (title, description)
    select 'Next wallpaper pack?', 'Vote for what we should build next'
    where not exists (
        select 1 from public.polls where title = 'Next wallpaper pack?'
    )
    returning id
)
insert into public.poll_options (poll_id, label, sort_order)
select p.id, x.label, x.ord
from p,
    (values
        ('Cyberpunk Rain', 1),
        ('Lo-fi Rooms', 2),
        ('Space Odyssey', 3),
        ('Anime Streets', 4),
        ('Nature Macro', 5)
    ) as x(label, ord);

notify pgrst, 'reload schema';
