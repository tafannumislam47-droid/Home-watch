-- Home Watch: secure signalling schema foundation.
-- Run this in Supabase SQL Editor. No anon table policies are created:
-- clients must use vetted RPC functions (to be added with the app integration).
create extension if not exists pgcrypto;

create table if not exists public.watch_sessions (
    id uuid primary key default gen_random_uuid(),
    pairing_code_hash text not null unique,
    owner_token_hash text not null,
    viewer_token_hash text,
    created_at timestamptz not null default now(),
    expires_at timestamptz not null default (now() + interval '10 minutes'),
    closed_at timestamptz,
    constraint watch_sessions_expiry check (expires_at > created_at)
);

create table if not exists public.watch_signals (
    id bigint generated always as identity primary key,
    session_id uuid not null references public.watch_sessions(id) on delete cascade,
    sender_role text not null check (sender_role in ('owner', 'viewer')),
    payload jsonb not null,
    created_at timestamptz not null default now()
);

create index if not exists watch_signals_session_created_idx
    on public.watch_signals(session_id, created_at);

alter table public.watch_sessions enable row level security;
alter table public.watch_signals enable row level security;

-- Intentionally no anon/authenticated table policies yet.
-- Never expose the Supabase service_role key in the Android app.
-- The app must call narrowly-scoped SECURITY DEFINER RPC functions that
-- verify hashed, high-entropy pairing/session tokens before reading or
-- writing signalling messages. Add rate limits and short session expiry.
