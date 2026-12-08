-- Isolated Firebase third-party-auth adaptation proposal only: NOT deployed or validated.
-- Firebase UID is the verified JWT `sub` text claim, never a Supabase Auth UUID.
-- Requires Supabase Firebase provider registration and Firebase tokens with role="authenticated".
-- Run only after identity mapping, schema ownership, privacy, abuse-policy and security review.
create schema if not exists bitacorner_internal;
revoke all on schema bitacorner_internal from public, anon, authenticated;
grant usage on schema bitacorner_internal to service_role;
grant usage on schema bitacorner_internal to authenticated;

-- Fail closed unless the verified JWT is for the one explicitly configured Firebase project.
-- Replace BOTH sentinels only after verifying the Firebase Project ID. Until then, no UID is accepted.
-- The API must still validate JWT signature, expiry, issuer and audience via third-party auth setup.
-- Firebase UIDs are opaque strings; no UUID cast or Supabase Auth mapping is attempted.
create or replace function bitacorner_internal.bc_chat_current_firebase_uid()
returns text
language sql stable
set search_path = pg_catalog
as $$
  select case
    when auth.jwt()->>'role' = 'authenticated'
      and auth.jwt()->>'iss' = 'https://securetoken.google.com/REPLACE_WITH_VERIFIED_FIREBASE_PROJECT_ID'
      and auth.jwt()->>'aud' = 'REPLACE_WITH_VERIFIED_FIREBASE_PROJECT_ID'
      and auth.jwt()->>'sub' is not null
      and char_length(auth.jwt()->>'sub') between 1 and 128
      and auth.jwt()->>'sub' = btrim(auth.jwt()->>'sub')
      and auth.jwt()->>'sub' !~ '[[:cntrl:]]'
    then auth.jwt()->>'sub'
    else null
  end
$$;
revoke all on function bitacorner_internal.bc_chat_current_firebase_uid() from public, anon;
grant execute on function bitacorner_internal.bc_chat_current_firebase_uid() to authenticated, service_role;

create table if not exists public.bc_chat_invitations (
  id uuid primary key default gen_random_uuid(),
  sender_id text not null default (bitacorner_internal.bc_chat_current_firebase_uid()),
  recipient_id text not null,
  consent boolean not null default false,
  status text not null default 'pending' check (status in ('pending','accepted','declined')),
  created_at timestamptz not null default statement_timestamp(),
  responded_at timestamptz,
  constraint bc_chat_sender_uid_valid check (
    char_length(sender_id) between 1 and 128 and sender_id = btrim(sender_id) and sender_id !~ '[[:cntrl:]]'
  ),
  constraint bc_chat_recipient_uid_valid check (
    char_length(recipient_id) between 1 and 128 and recipient_id = btrim(recipient_id) and recipient_id !~ '[[:cntrl:]]'
  ),
  constraint bc_chat_no_self_invite check (sender_id <> recipient_id),
  constraint bc_chat_consent_required check (consent is true),
  constraint bc_chat_response_state check (
    (status = 'pending' and responded_at is null) or
    (status in ('accepted','declined') and responded_at is not null)
  )
);
create unique index if not exists bc_chat_one_pending_invite
  on public.bc_chat_invitations(sender_id, recipient_id) where status = 'pending';

create table if not exists public.bc_chat_conversations (
  id uuid primary key default gen_random_uuid(),
  invitation_id uuid not null unique references public.bc_chat_invitations(id) on delete cascade,
  created_at timestamptz not null default statement_timestamp()
);

create table if not exists public.bc_chat_messages (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.bc_chat_conversations(id) on delete cascade,
  sender_id text not null default (bitacorner_internal.bc_chat_current_firebase_uid()),
  body text not null check (char_length(btrim(body)) between 1 and 4000),
  created_at timestamptz not null default statement_timestamp(),
  constraint bc_chat_message_sender_uid_valid check (
    char_length(sender_id) between 1 and 128 and sender_id = btrim(sender_id) and sender_id !~ '[[:cntrl:]]'
  )
);
create index if not exists bc_chat_messages_conversation_time
  on public.bc_chat_messages(conversation_id, created_at desc);

-- Private transactional outbox stores source references only, never message text or recipients.
create table if not exists bitacorner_internal.bc_chat_push_outbox (
  event_id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.bc_chat_conversations(id) on delete cascade,
  message_id uuid not null unique references public.bc_chat_messages(id) on delete cascade,
  created_at timestamptz not null default statement_timestamp(),
  attempts integer not null default 0 check (attempts >= 0),
  lease_until timestamptz
);
alter table bitacorner_internal.bc_chat_push_outbox enable row level security;
alter table bitacorner_internal.bc_chat_push_outbox force row level security;
revoke all on table bitacorner_internal.bc_chat_push_outbox from public, anon, authenticated;
grant select, update on table bitacorner_internal.bc_chat_push_outbox to service_role;

alter table public.bc_chat_invitations enable row level security;
alter table public.bc_chat_invitations force row level security;
alter table public.bc_chat_conversations enable row level security;
alter table public.bc_chat_conversations force row level security;
alter table public.bc_chat_messages enable row level security;
alter table public.bc_chat_messages force row level security;

revoke all on table public.bc_chat_invitations, public.bc_chat_conversations, public.bc_chat_messages from public, anon, authenticated;
grant select on public.bc_chat_invitations, public.bc_chat_conversations, public.bc_chat_messages to authenticated;
grant insert (recipient_id, consent) on public.bc_chat_invitations to authenticated;
grant update (status) on public.bc_chat_invitations to authenticated;
-- The accepted-invitation trigger runs as the caller; this narrow grant and policy
-- allow only a participant in an already accepted invite to create its conversation.
grant insert (invitation_id) on public.bc_chat_conversations to authenticated;
grant insert (conversation_id, body) on public.bc_chat_messages to authenticated;

drop policy if exists bc_chat_invite_read_participant on public.bc_chat_invitations;
create policy bc_chat_invite_read_participant on public.bc_chat_invitations
  for select to authenticated using (
    (select bitacorner_internal.bc_chat_current_firebase_uid()) is not null and
    (select bitacorner_internal.bc_chat_current_firebase_uid()) in (sender_id, recipient_id)
  );
drop policy if exists bc_chat_invite_create_sender on public.bc_chat_invitations;
create policy bc_chat_invite_create_sender on public.bc_chat_invitations
  for insert to authenticated with check (
    (select bitacorner_internal.bc_chat_current_firebase_uid()) is not null and
    sender_id = (select bitacorner_internal.bc_chat_current_firebase_uid()) and
    recipient_id <> (select bitacorner_internal.bc_chat_current_firebase_uid()) and consent is true and
    status = 'pending' and responded_at is null
  );
drop policy if exists bc_chat_invite_recipient_respond on public.bc_chat_invitations;
create policy bc_chat_invite_recipient_respond on public.bc_chat_invitations
  for update to authenticated
  using (
    (select bitacorner_internal.bc_chat_current_firebase_uid()) is not null and
    recipient_id = (select bitacorner_internal.bc_chat_current_firebase_uid()) and status = 'pending'
  )
  with check (
    (select bitacorner_internal.bc_chat_current_firebase_uid()) is not null and
    recipient_id = (select bitacorner_internal.bc_chat_current_firebase_uid()) and
    status in ('accepted','declined') and responded_at is not null
  );

drop policy if exists bc_chat_conversation_create_accepted_member on public.bc_chat_conversations;
create policy bc_chat_conversation_create_accepted_member on public.bc_chat_conversations
  for insert to authenticated with check (
    (select bitacorner_internal.bc_chat_current_firebase_uid()) is not null and
    exists (select 1 from public.bc_chat_invitations i
      where i.id = invitation_id and i.status = 'accepted'
        and (select bitacorner_internal.bc_chat_current_firebase_uid()) in (i.sender_id, i.recipient_id))
  );

drop policy if exists bc_chat_conversation_read_member on public.bc_chat_conversations;
create policy bc_chat_conversation_read_member on public.bc_chat_conversations
  for select to authenticated using (
    (select bitacorner_internal.bc_chat_current_firebase_uid()) is not null and
    exists (select 1 from public.bc_chat_invitations i
      where i.id = invitation_id and i.status = 'accepted'
        and (select bitacorner_internal.bc_chat_current_firebase_uid()) in (i.sender_id, i.recipient_id))
  );
drop policy if exists bc_chat_message_read_member on public.bc_chat_messages;
create policy bc_chat_message_read_member on public.bc_chat_messages
  for select to authenticated using (
    (select bitacorner_internal.bc_chat_current_firebase_uid()) is not null and
    exists (select 1 from public.bc_chat_conversations c
      join public.bc_chat_invitations i on i.id = c.invitation_id
      where c.id = conversation_id and i.status = 'accepted'
        and (select bitacorner_internal.bc_chat_current_firebase_uid()) in (i.sender_id, i.recipient_id))
  );
drop policy if exists bc_chat_message_create_member on public.bc_chat_messages;
create policy bc_chat_message_create_member on public.bc_chat_messages
  for insert to authenticated with check (
    (select bitacorner_internal.bc_chat_current_firebase_uid()) is not null and
    sender_id = (select bitacorner_internal.bc_chat_current_firebase_uid()) and exists (
      select 1 from public.bc_chat_conversations c
      join public.bc_chat_invitations i on i.id = c.invitation_id
      where c.id = conversation_id and i.status = 'accepted'
        and (select bitacorner_internal.bc_chat_current_firebase_uid()) in (i.sender_id, i.recipient_id))
  );

-- Responses can only move pending -> accepted/declined; the server stamps time.
create or replace function public.bc_chat_stamp_invitation_response()
returns trigger language plpgsql set search_path = pg_catalog as $$
begin
  if old.status <> 'pending' or new.status not in ('accepted','declined') then
    raise exception 'invalid invitation transition';
  end if;
  new.responded_at := statement_timestamp();
  return new;
end;
$$;
revoke all on function public.bc_chat_stamp_invitation_response() from public, anon, authenticated;
drop trigger if exists bc_chat_stamp_invitation_response on public.bc_chat_invitations;
create trigger bc_chat_stamp_invitation_response before update of status on public.bc_chat_invitations
  for each row execute function public.bc_chat_stamp_invitation_response();

-- Acceptance and conversation creation are atomic in the same transaction.
-- Remove any legacy public trigger/function before installing its private replacement.
drop trigger if exists bc_chat_open_accepted_invitation on public.bc_chat_invitations;
drop function if exists public.bc_chat_open_accepted_invitation();
-- SECURITY INVOKER: the narrow authenticated INSERT grant + accepted-member RLS policy
-- above lets this trigger create only the participant-visible conversation. No owner-level
-- RLS bypass is needed for this path.
create or replace function bitacorner_internal.bc_chat_open_accepted_invitation()
returns trigger language plpgsql security invoker set search_path = pg_catalog as $$
begin
  if old.status = 'pending' and new.status = 'accepted' then
    insert into public.bc_chat_conversations(invitation_id) values (new.id)
      on conflict (invitation_id) do nothing;
  end if;
  return new;
end;
$$;
revoke all on function bitacorner_internal.bc_chat_open_accepted_invitation() from public, anon, authenticated;
drop trigger if exists bc_chat_open_accepted_invitation on public.bc_chat_invitations;
create trigger bc_chat_open_accepted_invitation after update of status on public.bc_chat_invitations
  for each row execute function bitacorner_internal.bc_chat_open_accepted_invitation();

-- Enqueue only authenticated user-originated committed messages; worker must resolve recipient
-- from the accepted invitation and re-check membership, consent, blocks and device state.
create or replace function bitacorner_internal.bc_chat_enqueue_push_reference()
returns trigger language plpgsql security definer
set search_path = pg_catalog as $$
begin
  if bitacorner_internal.bc_chat_current_firebase_uid() is null
    or new.sender_id is distinct from bitacorner_internal.bc_chat_current_firebase_uid() then
    return new;
  end if;
  insert into bitacorner_internal.bc_chat_push_outbox(conversation_id, message_id)
  values (new.conversation_id, new.id) on conflict (message_id) do nothing;
  return new;
end;
$$;
revoke all on function bitacorner_internal.bc_chat_enqueue_push_reference() from public, anon, authenticated;
drop trigger if exists bc_chat_message_enqueue_push_reference on public.bc_chat_messages;
create trigger bc_chat_message_enqueue_push_reference after insert on public.bc_chat_messages
  for each row execute function bitacorner_internal.bc_chat_enqueue_push_reference();

comment on table bitacorner_internal.bc_chat_push_outbox is
  'Private source references only; no client access, recipient, token, text, sender label, or sender function is implemented.';
