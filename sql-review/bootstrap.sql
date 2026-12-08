-- Disposable PostgreSQL CI harness only. Run as the database superuser on a FRESH database.
-- Never apply to Supabase, production, or a database with real data.
\set ON_ERROR_STOP on

create role anon nologin nosuperuser nobypassrls nocreatedb nocreaterole noreplication;
create role authenticated nologin nosuperuser nobypassrls nocreatedb nocreaterole noreplication;
create role service_role nologin nosuperuser bypassrls nocreatedb nocreaterole noreplication;
create role bc_chat_rpc_owner nologin nosuperuser nobypassrls nocreatedb nocreaterole noreplication noinherit;

create schema auth;
create function auth.jwt() returns jsonb
language sql stable set search_path=pg_catalog
as $$ select nullif(current_setting('request.jwt.claims', true), '')::jsonb $$;
grant usage on schema auth to anon, authenticated, service_role, bc_chat_rpc_owner;
grant execute on function auth.jwt() to anon, authenticated, service_role, bc_chat_rpc_owner;

-- Resolve includes relative to this file. These are the two existing staged migrations.
\ir migrations/001_private_chat_core_and_push_outbox_review_only.sql
\ir migrations/002_ordering_and_outbox_review_only.sql

-- The source migration deliberately has Firebase project sentinels. Replace only inside
-- this disposable harness with a synthetic project; no JWT signature is validated here.
create or replace function bitacorner_internal.bc_chat_current_firebase_uid()
returns text language sql stable set search_path=pg_catalog as $$
  select case
    when auth.jwt()->>'role'='authenticated'
      and auth.jwt()->>'iss'='https://securetoken.google.com/bitacorner-ci-project'
      and auth.jwt()->>'aud'='bitacorner-ci-project'
      and auth.jwt()->>'sub' is not null
      and char_length(auth.jwt()->>'sub') between 1 and 128
      and auth.jwt()->>'sub'=btrim(auth.jwt()->>'sub')
      and auth.jwt()->>'sub' !~ '[[:cntrl:]]'
    then auth.jwt()->>'sub' else null end
$$;

-- Fixture lifecycle uses the same invitation/RLS/trigger path as clients.
set role authenticated;
select set_config('request.jwt.claims', '{"role":"authenticated","iss":"https://securetoken.google.com/bitacorner-ci-project","aud":"bitacorner-ci-project","sub":"sender-A"}', false);
insert into public.bc_chat_invitations(recipient_id,consent) values ('recipient-B',true) returning id as invite_id
\gset
select set_config('request.jwt.claims', '{"role":"authenticated","iss":"https://securetoken.google.com/bitacorner-ci-project","aud":"bitacorner-ci-project","sub":"recipient-B"}', false);
update public.bc_chat_invitations set status='accepted' where id=:'invite_id'::uuid;
select id as conversation_id from public.bc_chat_conversations where invitation_id=:'invite_id'::uuid
\gset

-- A bad project claim must fail closed; then the authorized sender sends once.
select set_config('request.jwt.claims', '{"role":"authenticated","iss":"https://wrong.invalid","aud":"bitacorner-ci-project","sub":"sender-A"}', false);
do $$ begin
  if bitacorner_internal.bc_chat_current_firebase_uid() is not null then raise exception 'bad issuer accepted'; end if;
end $$;
select set_config('request.jwt.claims', '{"role":"authenticated","iss":"https://securetoken.google.com/bitacorner-ci-project","aud":"bitacorner-ci-project","sub":"sender-A"}', false);
select message_id,conversation_id,body,created_at,replayed::text as replayed
from public.bc_chat_send_message(:'conversation_id'::uuid,'00000000-0000-4000-8000-000000000001'::uuid,'hello from CI')
\gset first_
\if :first_replayed
  \echo 'FAIL: first send marked replayed'
  \quit 1
\endif

-- Same key + same payload returns the original message and marks it replayed.
select message_id,conversation_id,body,created_at,replayed::text as replayed
from public.bc_chat_send_message(:'conversation_id'::uuid,'00000000-0000-4000-8000-000000000001'::uuid,'hello from CI')
\gset retry_
\if :retry_replayed
\else
  \echo 'FAIL: retry was not marked replayed'
  \quit 1
\endif
select (:'first_message_id' = :'retry_message_id')::text as same_id
\gset
\if :same_id
\else
  \echo 'FAIL: retry returned a different message ID'
  \quit 1
\endif
select set_config('test.conversation_id', :'conversation_id', false);

-- Reusing a key with a different payload must be rejected (23505).
do $$ begin
  begin
    perform * from public.bc_chat_send_message(current_setting('test.conversation_id')::uuid,
      '00000000-0000-4000-8000-000000000001'::uuid,'different payload');
    raise exception 'idempotency conflict unexpectedly accepted';
  exception when unique_violation then null;
  end;
end $$;

-- Sender can read; direct table reads and outbox reads are denied to API clients.
do $$ declare n integer; own boolean; msg text; begin
  select count(*),bool_and(is_own),max(body) into n,own,msg
    from public.bc_chat_list_messages(current_setting('test.conversation_id')::uuid,10,null,null);
  if n<>1 or own is distinct from true or msg<>'hello from CI' then raise exception 'sender safe-read assertion failed'; end if;
  begin perform 1 from public.bc_chat_messages; raise exception 'direct message table read unexpectedly allowed';
    exception when insufficient_privilege then null; end;
  begin perform 1 from bitacorner_internal.bc_chat_push_outbox; raise exception 'outbox read unexpectedly allowed';
    exception when insufficient_privilege then null; end;
end $$;

-- Recipient can read the same message, but it must not be marked as their own.
select set_config('request.jwt.claims', '{"role":"authenticated","iss":"https://securetoken.google.com/bitacorner-ci-project","aud":"bitacorner-ci-project","sub":"recipient-B"}', false);
do $$ declare n integer; own boolean; begin
  select count(*),bool_or(is_own) into n,own
    from public.bc_chat_list_messages(current_setting('test.conversation_id')::uuid,10,null,null);
  if n<>1 or own is distinct from false then raise exception 'recipient safe-read assertion failed'; end if;
end $$;

-- Non-participant cannot read or send; invitation RLS also reveals no row.
select set_config('request.jwt.claims', '{"role":"authenticated","iss":"https://securetoken.google.com/bitacorner-ci-project","aud":"bitacorner-ci-project","sub":"outsider-C"}', false);
do $$ declare n integer; begin
  select count(*) into n from public.bc_chat_invitations;
  if n<>0 then raise exception 'outsider saw an invitation'; end if;
  begin
    perform * from public.bc_chat_list_messages(current_setting('test.conversation_id')::uuid,10,null,null);
    raise exception 'outsider read unexpectedly allowed';
  exception when insufficient_privilege then null; end;
  begin
    perform * from public.bc_chat_send_message(current_setting('test.conversation_id')::uuid,
      '00000000-0000-4000-8000-000000000002'::uuid,'unauthorized');
    raise exception 'outsider send unexpectedly allowed';
  exception when insufficient_privilege then null; end;
end $$;

reset role;
-- PostgreSQL superuser checks private outbox invariants and replay did not enqueue twice.
do $$ declare n integer; bad integer; begin
  select count(*) into n from bitacorner_internal.bc_chat_push_outbox;
  if n<>1 then raise exception 'expected one outbox event, got %',n; end if;
  select count(*) into bad from bitacorner_internal.bc_chat_push_outbox o
    join public.bc_chat_messages m on m.id=o.message_id
    where o.conversation_id<>m.conversation_id;
  if bad<>0 then raise exception 'outbox reference mismatch'; end if;
  if exists (select 1 from pg_catalog.pg_attribute where attrelid='bitacorner_internal.bc_chat_push_outbox'::regclass
    and attnum>0 and not attisdropped and attname in ('body','recipient_id','sender_id','device_token')) then
    raise exception 'outbox unexpectedly contains message or recipient data'; end if;
end $$;
\echo 'PASS: isolated chat migration harness assertions completed'
