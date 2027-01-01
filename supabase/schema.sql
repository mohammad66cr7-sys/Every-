-- HAMKHARJ / Supabase schema
-- Apply this file in the SQL Editor of a dedicated Supabase project.
-- Never put the service_role key in the Android app.

create extension if not exists pgcrypto;

create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  display_name text not null default '',
  created_at timestamptz not null default now()
);

create table if not exists public.expense_groups (
  id uuid primary key default gen_random_uuid(),
  name text not null check (length(trim(name)) between 1 and 80),
  created_by uuid not null references auth.users(id),
  created_at timestamptz not null default now()
);

create table if not exists public.group_members (
  group_id uuid not null references public.expense_groups(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  role text not null default 'member' check (role in ('owner','member')),
  joined_at timestamptz not null default now(),
  primary key (group_id, user_id)
);

create table if not exists public.group_invites (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.expense_groups(id) on delete cascade,
  token_hash text not null unique,
  created_by uuid not null references auth.users(id),
  expires_at timestamptz not null,
  max_uses integer not null default 1 check (max_uses between 1 and 100),
  use_count integer not null default 0 check (use_count >= 0),
  revoked_at timestamptz,
  created_at timestamptz not null default now()
);

create table if not exists public.group_expenses (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.expense_groups(id) on delete cascade,
  title text not null check (length(trim(title)) between 1 and 160),
  total_amount bigint not null check (total_amount > 0),
  paid_by uuid not null references auth.users(id),
  created_by uuid not null references auth.users(id),
  payment_type text not null default 'CASH' check (payment_type in ('CASH','NON_CASH')),
  status text not null default 'PENDING' check (status in ('PENDING','APPROVED','REJECTED')),
  reviewed_by uuid references auth.users(id),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.expense_shares (
  id uuid primary key default gen_random_uuid(),
  expense_id uuid not null references public.group_expenses(id) on delete cascade,
  user_id uuid not null references auth.users(id),
  share_amount bigint not null check (share_amount >= 0),
  unique (expense_id, user_id)
);

create index if not exists idx_group_members_user on public.group_members(user_id);
create index if not exists idx_group_expenses_group_created on public.group_expenses(group_id, created_at desc);
create index if not exists idx_expense_shares_user on public.expense_shares(user_id);

-- Create an owner membership atomically with a new group.
create or replace function public.create_expense_group(p_name text)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare v_group_id uuid;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  if length(trim(coalesce(p_name,''))) not between 1 and 80 then
    raise exception 'Group name must be 1 to 80 characters';
  end if;
  insert into public.expense_groups(name, created_by)
  values (trim(p_name), auth.uid()) returning id into v_group_id;
  insert into public.group_members(group_id,user_id,role)
  values (v_group_id,auth.uid(),'owner');
  return v_group_id;
end;
$$;

-- The raw invite code is returned once. Only its SHA-256 hash is stored.
create or replace function public.create_group_invite(
  p_group_id uuid,
  p_expires_in_days integer default 7,
  p_max_uses integer default 1
)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare v_code text;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  if not exists (
    select 1 from public.group_members
    where group_id=p_group_id and user_id=auth.uid()
  ) then raise exception 'Only group members can invite'; end if;
  if p_expires_in_days not between 1 and 30 then raise exception 'Expiry must be 1 to 30 days'; end if;
  if p_max_uses not between 1 and 100 then raise exception 'Invite uses must be 1 to 100'; end if;
  v_code := encode(gen_random_bytes(18),'hex');
  insert into public.group_invites(group_id,token_hash,created_by,expires_at,max_uses)
  values (p_group_id,encode(digest(v_code,'sha256'),'hex'),auth.uid(),
          now() + make_interval(days => p_expires_in_days),p_max_uses);
  return v_code;
end;
$$;

-- Accepting an invite joins the authenticated account to the group.
create or replace function public.accept_group_invite(p_code text)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare v_invite public.group_invites%rowtype;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  if length(coalesce(p_code,'')) <> 36 then raise exception 'Invalid invite code'; end if;
  select * into v_invite
  from public.group_invites
  where token_hash=encode(digest(p_code,'sha256'),'hex')
    and revoked_at is null and expires_at > now() and use_count < max_uses
  for update;
  if not found then raise exception 'Invite is invalid, expired, or already used'; end if;
  insert into public.group_members(group_id,user_id,role)
  values(v_invite.group_id,auth.uid(),'member')
  on conflict(group_id,user_id) do nothing;
  update public.group_invites set use_count=use_count+1 where id=v_invite.id;
  return v_invite.group_id;
end;
$$;

-- Expense creation and editing are RPC-only so the total of shares is checked atomically.
create or replace function public.create_group_expense(
  p_group_id uuid,p_title text,p_total_amount bigint,p_paid_by uuid,
  p_payment_type text,p_shares jsonb
)
returns uuid
language plpgsql
security definer
set search_path = public
as $
declare v_expense_id uuid; v_share_total bigint; v_share_count integer; v_member_count integer;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  if not public.is_group_member(p_group_id) then raise exception 'Not a group member'; end if;
  if not public.is_group_member_for_user(p_group_id,p_paid_by) then raise exception 'Payer is not a group member'; end if;
  if length(trim(coalesce(p_title,''))) not between 1 and 160 then raise exception 'Invalid expense title'; end if;
  if p_total_amount is null or p_total_amount <= 0 then raise exception 'Invalid expense amount'; end if;
  if p_payment_type not in ('CASH','NON_CASH') then raise exception 'Invalid payment type'; end if;
  if jsonb_typeof(p_shares) <> 'array' or jsonb_array_length(p_shares)=0 then raise exception 'Shares are required'; end if;
  select coalesce(sum(x.share_amount),0),count(*),count(distinct x.user_id)
    into v_share_total,v_share_count,v_member_count
  from jsonb_to_recordset(p_shares) as x(user_id uuid,share_amount bigint);
  if v_share_total <> p_total_amount or v_share_count <> v_member_count then
    raise exception 'Shares must be unique and equal the expense total';
  end if;
  if exists(
    select 1 from jsonb_to_recordset(p_shares) as x(user_id uuid,share_amount bigint)
    where x.share_amount < 0 or not public.is_group_member_for_user(p_group_id,x.user_id)
  ) then raise exception 'Invalid share member or amount'; end if;
  if exists(
    select 1 from public.group_expenses e
    where e.group_id=p_group_id and e.paid_by=p_paid_by
      and e.total_amount=p_total_amount and lower(trim(e.title))=lower(trim(p_title))
      and e.created_at > now()-interval '2 minutes'
  ) then raise exception 'Possible duplicate expense'; end if;
  insert into public.group_expenses(group_id,title,total_amount,paid_by,created_by,payment_type)
  values(p_group_id,trim(p_title),p_total_amount,p_paid_by,auth.uid(),p_payment_type)
  returning id into v_expense_id;
  insert into public.expense_shares(expense_id,user_id,share_amount)
  select v_expense_id,x.user_id,x.share_amount
  from jsonb_to_recordset(p_shares) as x(user_id uuid,share_amount bigint);
  return v_expense_id;
end;
$;

create or replace function public.update_group_expense(
  p_expense_id uuid,p_title text,p_total_amount bigint,p_paid_by uuid,
  p_payment_type text,p_shares jsonb
)
returns void
language plpgsql
security definer
set search_path = public
as $
declare v_expense public.group_expenses%rowtype; v_share_total bigint; v_share_count integer; v_member_count integer;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  select * into v_expense from public.group_expenses where id=p_expense_id for update;
  if not found or v_expense.created_by<>auth.uid() or v_expense.status<>'PENDING' then
    raise exception 'Only your pending expenses can be edited';
  end if;
  if not public.is_group_member_for_user(v_expense.group_id,p_paid_by) then raise exception 'Payer is not a group member'; end if;
  if length(trim(coalesce(p_title,''))) not between 1 and 160 or p_total_amount<=0 then raise exception 'Invalid expense data'; end if;
  if p_payment_type not in ('CASH','NON_CASH') then raise exception 'Invalid payment type'; end if;
  if jsonb_typeof(p_shares)<>'array' or jsonb_array_length(p_shares)=0 then raise exception 'Shares are required'; end if;
  select coalesce(sum(x.share_amount),0),count(*),count(distinct x.user_id)
    into v_share_total,v_share_count,v_member_count
  from jsonb_to_recordset(p_shares) as x(user_id uuid,share_amount bigint);
  if v_share_total<>p_total_amount or v_share_count<>v_member_count then raise exception 'Shares must be unique and equal total'; end if;
  if exists(select 1 from jsonb_to_recordset(p_shares) as x(user_id uuid,share_amount bigint)
            where x.share_amount<0 or not public.is_group_member_for_user(v_expense.group_id,x.user_id)) then
    raise exception 'Invalid share member or amount';
  end if;
  update public.group_expenses
  set title=trim(p_title),total_amount=p_total_amount,paid_by=p_paid_by,payment_type=p_payment_type,updated_at=now()
  where id=p_expense_id;
  delete from public.expense_shares where expense_id=p_expense_id;
  insert into public.expense_shares(expense_id,user_id,share_amount)
  select p_expense_id,x.user_id,x.share_amount
  from jsonb_to_recordset(p_shares) as x(user_id uuid,share_amount bigint);
end;
$;

-- A different member reviews a pending expense; creators cannot approve their own submission.
create or replace function public.review_group_expense(p_expense_id uuid,p_approved boolean)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare v_expense public.group_expenses%rowtype;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  select * into v_expense from public.group_expenses where id=p_expense_id for update;
  if not found then raise exception 'Expense not found'; end if;
  if not exists(select 1 from public.group_members where group_id=v_expense.group_id and user_id=auth.uid()) then
    raise exception 'Only group members can review';
  end if;
  if v_expense.created_by=auth.uid() then raise exception 'You cannot review your own expense'; end if;
  if v_expense.status <> 'PENDING' then raise exception 'Expense is not pending'; end if;
  update public.group_expenses
  set status=case when p_approved then 'APPROVED' else 'REJECTED' end,
      reviewed_by=auth.uid(),updated_at=now()
  where id=p_expense_id;
end;
$$;

alter table public.profiles enable row level security;
alter table public.expense_groups enable row level security;
alter table public.group_members enable row level security;
alter table public.group_invites enable row level security;
alter table public.group_expenses enable row level security;
alter table public.expense_shares enable row level security;

create policy "profile read authenticated" on public.profiles
for select to authenticated using (true);
create policy "profile insert self" on public.profiles
for insert to authenticated with check (id=auth.uid());
create policy "profile update self" on public.profiles
for update to authenticated using (id=auth.uid()) with check (id=auth.uid());

create policy "members read groups" on public.expense_groups
for select to authenticated using (
  exists(select 1 from public.group_members m where m.group_id=id and m.user_id=auth.uid())
);
create policy "group members read membership" on public.group_members
for select to authenticated using (
  exists(select 1 from public.group_members mine where mine.group_id=group_id and mine.user_id=auth.uid())
);

create policy "members read expenses" on public.group_expenses
for select to authenticated using (
  exists(select 1 from public.group_members m where m.group_id=group_id and m.user_id=auth.uid())
);
create policy "members create expenses" on public.group_expenses
for insert to authenticated with check (
  created_by=auth.uid()
  and exists(select 1 from public.group_members m where m.group_id=group_id and m.user_id=auth.uid())
  and exists(select 1 from public.group_members payer where payer.group_id=group_id and payer.user_id=paid_by)
  and status='PENDING' and reviewed_by is null
);
create policy "creator edit pending expenses" on public.group_expenses
for update to authenticated using (created_by=auth.uid() and status='PENDING')
with check (created_by=auth.uid() and status='PENDING' and reviewed_by is null);

create policy "members read shares" on public.expense_shares
for select to authenticated using (
  exists(
    select 1 from public.group_expenses e
    join public.group_members m on m.group_id=e.group_id
    where e.id=expense_id and m.user_id=auth.uid()
  )
);
create policy "creator add pending shares" on public.expense_shares
for insert to authenticated with check (
  exists(select 1 from public.group_expenses e where e.id=expense_id and e.created_by=auth.uid() and e.status='PENDING')
  and exists(select 1 from public.group_expenses e join public.group_members m on m.group_id=e.group_id
             where e.id=expense_id and m.user_id=user_id)
);

revoke all on function public.create_expense_group(text) from public;
revoke all on function public.create_group_invite(uuid,integer,integer) from public;
revoke all on function public.accept_group_invite(text) from public;
revoke all on function public.review_group_expense(uuid,boolean) from public;
grant execute on function public.create_expense_group(text) to authenticated;
grant execute on function public.create_group_invite(uuid,integer,integer) to authenticated;
grant execute on function public.accept_group_invite(text) to authenticated;
grant execute on function public.review_group_expense(uuid,boolean) to authenticated;

-- Invite rows have no direct client policies: access is through the RPC functions.
