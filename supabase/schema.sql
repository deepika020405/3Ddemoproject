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

revoke all on function public.register_device_for_user(text, text, text) from public;
grant execute on function public.register_device_for_user(text, text, text) to authenticated;

revoke all on function public.remove_device_for_user(text, uuid) from public;
grant execute on function public.remove_device_for_user(text, uuid) to authenticated;

grant usage on schema public to authenticated;
revoke delete on table public.user_devices from authenticated;
grant select on table public.user_devices to authenticated;
grant select on table public.login_events to authenticated;

notify pgrst, 'reload schema';
