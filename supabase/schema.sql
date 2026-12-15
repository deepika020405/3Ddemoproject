-- Run this entire script in Supabase Dashboard -> SQL Editor.
-- Creates device-limit security tables and the RPC used by the Android app.

create extension if not exists pgcrypto;

create table if not exists public.user_devices (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references auth.users (id) on delete cascade,
    email text not null,
    device_id text not null,
    device_name text not null,
    created_at timestamptz not null default now(),
    last_seen_at timestamptz not null default now(),
    unique (user_id, device_id)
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

-- Users can read or remove their own registered phones, but cannot bypass the
-- 3-device limit by inserting directly; all registrations go through the RPC below.
drop policy if exists "Users can view own devices" on public.user_devices;
create policy "Users can view own devices"
    on public.user_devices
    for select
    to authenticated
    using (auth.uid() = user_id);

drop policy if exists "Users can remove own devices" on public.user_devices;
create policy "Users can remove own devices"
    on public.user_devices
    for delete
    to authenticated
    using (auth.uid() = user_id);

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

    select id into v_existing_id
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

    insert into public.user_devices (user_id, email, device_id, device_name)
    values (
        v_user_id,
        v_email,
        trim(p_device_id),
        coalesce(nullif(trim(p_device_name), ''), 'Android Device')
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
        'reason', 'registered'
    );
end;
$$;

revoke all on function public.register_device_for_user(text, text, text) from public;
grant execute on function public.register_device_for_user(text, text, text) to authenticated;

grant usage on schema public to authenticated;
grant select, delete on table public.user_devices to authenticated;
grant select on table public.login_events to authenticated;

notify pgrst, 'reload schema';
