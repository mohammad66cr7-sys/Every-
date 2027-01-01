-- HAMKHARJ / Supabase schema
-- Run in a dedicated Supabase project's SQL Editor.
-- The Android client must use only the publishable/anon key, never service_role.

create extension if not exists pgcrypto with schema extensions;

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
  primary key(group_id,user_id)
);
create table if not exists public.group_invites (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.expense_groups(id) on delete cascade,
  token_hash text not null unique,
  created_by uuid not null references auth.users(id),
  expires_at timestamptz not null,
  max_uses integer not null default 1 check(max_uses between 1 and 100),
  use_count integer not null default 0 check(use_count >= 0),
  revoked_at timestamptz,
  created_at timestamptz not null default now()
);
create table if not exists public.group_expenses (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.expense_groups(id) on delete cascade,
  title text not null check(length(trim(title)) between 1 and 160),
  total_amount bigint not null check(total_amount > 0),
  paid_by uuid not null references auth.users(id),
  created_by uuid not null references auth.users(id),
  payment_type text not null default 'CASH' check(payment_type in ('CASH','NON_CASH')),
  status text not null default 'PENDING' check(status in ('PENDING','APPROVED','REJECTED')),
  reviewed_by uuid references auth.users(id),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create table if not exists public.expense_shares (
  id uuid primary key default gen_random_uuid(),
  expense_id uuid not null references public.group_expenses(id) on delete cascade,
  user_id uuid not null references auth.users(id),
  share_amount bigint not null check(share_amount >= 0),
  unique(expense_id,user_id)
);

-- Personal debt ledger is shared only with the two people in each debt.
create table if not exists public.personal_debts (
  id uuid primary key default gen_random_uuid(),
  debtor_id uuid not null references auth.users(id),
  creditor_id uuid not null references auth.users(id),
  original_amount bigint not null check(original_amount > 0),
  note text not null default '',
  due_date date,
  created_by uuid not null references auth.users(id),
  created_at timestamptz not null default now(),
  check(debtor_id <> creditor_id)
);
create table if not exists public.personal_debt_payments (
  id uuid primary key default gen_random_uuid(),
  debt_id uuid not null references public.personal_debts(id) on delete cascade,
  payer_id uuid not null references auth.users(id),
  amount bigint not null check(amount > 0),
  note text not null default '',
  paid_at timestamptz not null default now()
);

create index if not exists idx_group_members_user on public.group_members(user_id);
create index if not exists idx_group_expenses_group_created on public.group_expenses(group_id,created_at desc);
create index if not exists idx_expense_shares_user on public.expense_shares(user_id);
create index if not exists idx_personal_debts_debtor on public.personal_debts(debtor_id);
create index if not exists idx_personal_debts_creditor on public.personal_debts(creditor_id);
create index if not exists idx_debt_payments_debt on public.personal_debt_payments(debt_id);

-- SECURITY DEFINER helpers avoid recursive RLS evaluation.
create or replace function public.is_group_member_for_user(p_group_id uuid,p_user_id uuid)
returns boolean language sql stable security definer set search_path=public
as $fn$
  select exists(select 1 from public.group_members where group_id=p_group_id and user_id=p_user_id);
$fn$;
create or replace function public.is_group_member(p_group_id uuid)
returns boolean language sql stable security definer set search_path=public
as $fn$
  select public.is_group_member_for_user(p_group_id,auth.uid());
$fn$;

create or replace function public.create_expense_group(p_name text)
returns uuid language plpgsql security definer set search_path=public
as $fn$
declare v_id uuid;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  if length(trim(coalesce(p_name,''))) not between 1 and 80 then raise exception 'Invalid group name'; end if;
  insert into public.expense_groups(name,created_by) values(trim(p_name),auth.uid()) returning id into v_id;
  insert into public.group_members(group_id,user_id,role) values(v_id,auth.uid(),'owner');
  return v_id;
end;
$fn$;

-- Only the hash is stored. The one-time raw code is returned to the inviter.
create or replace function public.create_group_invite(
  p_group_id uuid,p_expires_in_days integer default 7,p_max_uses integer default 1
)
returns text language plpgsql security definer set search_path=public
as $fn$
declare v_code text;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  if not public.is_group_member(p_group_id) then raise exception 'Only group members can invite'; end if;
  if p_expires_in_days not between 1 and 30 then raise exception 'Expiry must be 1 to 30 days'; end if;
  if p_max_uses not between 1 and 100 then raise exception 'Uses must be 1 to 100'; end if;
  v_code := encode(extensions.gen_random_bytes(18),'hex');
  insert into public.group_invites(group_id,token_hash,created_by,expires_at,max_uses)
  values(p_group_id,encode(extensions.digest(v_code,'sha256'),'hex'),auth.uid(),
         now()+make_interval(days=>p_expires_in_days),p_max_uses);
  return v_code;
end;
$fn$;

create or replace function public.accept_group_invite(p_code text)
returns uuid language plpgsql security definer set search_path=public
as $fn$
declare v_invite public.group_invites%rowtype; v_inserted integer;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  if length(coalesce(p_code,'')) <> 36 then raise exception 'Invalid invite code'; end if;
  select * into v_invite from public.group_invites
  where token_hash=encode(extensions.digest(p_code,'sha256'),'hex')
    and revoked_at is null and expires_at>now() and use_count<max_uses
  for update;
  if not found then raise exception 'Invite is invalid, expired, or exhausted'; end if;
  insert into public.group_members(group_id,user_id,role)
  values(v_invite.group_id,auth.uid(),'member') on conflict(group_id,user_id) do nothing;
  get diagnostics v_inserted = row_count;
  if v_inserted>0 then
    update public.group_invites set use_count=use_count+1 where id=v_invite.id;
  end if;
  return v_invite.group_id;
end;
$fn$;

-- Expense creation/editing is atomic: the server validates all shares and their sum.
create or replace function public.create_group_expense(
  p_group_id uuid,p_title text,p_total_amount bigint,p_paid_by uuid,
  p_payment_type text,p_shares jsonb
)
returns uuid language plpgsql security definer set search_path=public
as $fn$
declare v_id uuid; v_sum bigint; v_count integer; v_unique integer; v_users integer; v_amounts integer;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  if not public.is_group_member(p_group_id) then raise exception 'Not a group member'; end if;
  if not public.is_group_member_for_user(p_group_id,p_paid_by) then raise exception 'Payer is not a group member'; end if;
  if length(trim(coalesce(p_title,''))) not between 1 and 160 then raise exception 'Invalid title'; end if;
  if p_total_amount is null or p_total_amount<=0 then raise exception 'Invalid amount'; end if;
  if p_payment_type not in ('CASH','NON_CASH') then raise exception 'Invalid payment type'; end if;
  if jsonb_typeof(p_shares)<>'array' or jsonb_array_length(p_shares)=0 then raise exception 'Shares are required'; end if;
  select coalesce(sum(x.share_amount),0),count(*),count(distinct x.user_id),count(x.user_id),count(x.share_amount)
  into v_sum,v_count,v_unique,v_users,v_amounts
  from jsonb_to_recordset(p_shares) as x(user_id uuid,share_amount bigint);
  if v_sum<>p_total_amount or v_count<>v_unique or v_count<>v_users or v_count<>v_amounts then
    raise exception 'Shares must be unique, complete, and equal total';
  end if;
  if exists(select 1 from jsonb_to_recordset(p_shares) as x(user_id uuid,share_amount bigint)
            where x.share_amount<0 or not public.is_group_member_for_user(p_group_id,x.user_id)) then
    raise exception 'Invalid share member or amount';
  end if;
  if exists(select 1 from public.group_expenses e
            where e.group_id=p_group_id and e.paid_by=p_paid_by and e.total_amount=p_total_amount
              and lower(trim(e.title))=lower(trim(p_title)) and e.created_at>now()-interval '2 minutes') then
    raise exception 'Possible duplicate expense';
  end if;
  insert into public.group_expenses(group_id,title,total_amount,paid_by,created_by,payment_type)
  values(p_group_id,trim(p_title),p_total_amount,p_paid_by,auth.uid(),p_payment_type) returning id into v_id;
  insert into public.expense_shares(expense_id,user_id,share_amount)
  select v_id,x.user_id,x.share_amount from jsonb_to_recordset(p_shares) as x(user_id uuid,share_amount bigint);
  return v_id;
end;
$fn$;

create or replace function public.update_group_expense(
  p_expense_id uuid,p_title text,p_total_amount bigint,p_paid_by uuid,
  p_payment_type text,p_shares jsonb
)
returns void language plpgsql security definer set search_path=public
as $fn$
declare v_expense public.group_expenses%rowtype; v_sum bigint; v_count integer; v_unique integer; v_users integer; v_amounts integer;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  select * into v_expense from public.group_expenses where id=p_expense_id for update;
  if not found or v_expense.created_by<>auth.uid() or v_expense.status<>'PENDING' then
    raise exception 'Only your pending expenses can be edited';
  end if;
  if not public.is_group_member_for_user(v_expense.group_id,p_paid_by) then raise exception 'Invalid payer'; end if;
  if length(trim(coalesce(p_title,''))) not between 1 and 160 or p_total_amount is null or p_total_amount<=0 then raise exception 'Invalid expense'; end if;
  if p_payment_type not in ('CASH','NON_CASH') then raise exception 'Invalid payment type'; end if;
  if jsonb_typeof(p_shares)<>'array' or jsonb_array_length(p_shares)=0 then raise exception 'Shares are required'; end if;
  select coalesce(sum(x.share_amount),0),count(*),count(distinct x.user_id),count(x.user_id),count(x.share_amount)
  into v_sum,v_count,v_unique,v_users,v_amounts
  from jsonb_to_recordset(p_shares) as x(user_id uuid,share_amount bigint);
  if v_sum<>p_total_amount or v_count<>v_unique or v_count<>v_users or v_count<>v_amounts then
    raise exception 'Shares must be unique, complete, and equal total';
  end if;
  if exists(select 1 from jsonb_to_recordset(p_shares) as x(user_id uuid,share_amount bigint)
            where x.share_amount<0 or not public.is_group_member_for_user(v_expense.group_id,x.user_id)) then
    raise exception 'Invalid share member or amount';
  end if;
  update public.group_expenses set title=trim(p_title),total_amount=p_total_amount,paid_by=p_paid_by,
    payment_type=p_payment_type,updated_at=now() where id=p_expense_id;
  delete from public.expense_shares where expense_id=p_expense_id;
  insert into public.expense_shares(expense_id,user_id,share_amount)
  select p_expense_id,x.user_id,x.share_amount from jsonb_to_recordset(p_shares) as x(user_id uuid,share_amount bigint);
end;
$fn$;

create or replace function public.review_group_expense(p_expense_id uuid,p_approved boolean)
returns void language plpgsql security definer set search_path=public
as $fn$
declare v_expense public.group_expenses%rowtype;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  select * into v_expense from public.group_expenses where id=p_expense_id for update;
  if not found then raise exception 'Expense not found'; end if;
  if not public.is_group_member(v_expense.group_id) then raise exception 'Only group members can review'; end if;
  if v_expense.created_by=auth.uid() then raise exception 'You cannot review your own expense'; end if;
  if v_expense.status<>'PENDING' then raise exception 'Expense is not pending'; end if;
  update public.group_expenses set status=case when p_approved then 'APPROVED' else 'REJECTED' end,
    reviewed_by=auth.uid(),updated_at=now() where id=p_expense_id;
end;
$fn$;

create or replace function public.create_personal_debt(
  p_debtor_id uuid,p_creditor_id uuid,p_amount bigint,p_note text default '',p_due_date date default null
)
returns uuid language plpgsql security definer set search_path=public
as $fn$
declare v_id uuid;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  if p_debtor_id=p_creditor_id or auth.uid() not in (p_debtor_id,p_creditor_id) then raise exception 'Invalid debt participants'; end if;
  if p_amount is null or p_amount<=0 then raise exception 'Invalid debt amount'; end if;
  insert into public.personal_debts(debtor_id,creditor_id,original_amount,note,due_date,created_by)
  values(p_debtor_id,p_creditor_id,p_amount,coalesce(p_note,''),p_due_date,auth.uid()) returning id into v_id;
  return v_id;
end;
$fn$;

create or replace function public.record_personal_repayment(p_debt_id uuid,p_amount bigint,p_note text default '')
returns uuid language plpgsql security definer set search_path=public
as $fn$
declare v_debt public.personal_debts%rowtype; v_paid bigint; v_id uuid;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  select * into v_debt from public.personal_debts where id=p_debt_id for update;
  if not found then raise exception 'Debt not found'; end if;
  if auth.uid()<>v_debt.debtor_id then raise exception 'Only the debtor can repay'; end if;
  if p_amount is null or p_amount<=0 then raise exception 'Invalid repayment'; end if;
  select coalesce(sum(amount),0) into v_paid from public.personal_debt_payments where debt_id=p_debt_id;
  if p_amount>v_debt.original_amount-v_paid then raise exception 'Repayment exceeds outstanding debt'; end if;
  insert into public.personal_debt_payments(debt_id,payer_id,amount,note)
  values(p_debt_id,auth.uid(),p_amount,coalesce(p_note,'')) returning id into v_id;
  return v_id;
end;
$fn$;

alter table public.profiles enable row level security;
alter table public.expense_groups enable row level security;
alter table public.group_members enable row level security;
alter table public.group_invites enable row level security;
alter table public.group_expenses enable row level security;
alter table public.expense_shares enable row level security;
alter table public.personal_debts enable row level security;
alter table public.personal_debt_payments enable row level security;

create policy "profiles readable by signed-in users" on public.profiles
for select to authenticated using(true);
create policy "users insert own profile" on public.profiles
for insert to authenticated with check(id=auth.uid());
create policy "users update own profile" on public.profiles
for update to authenticated using(id=auth.uid()) with check(id=auth.uid());

create policy "members read groups" on public.expense_groups
for select to authenticated using(public.is_group_member(expense_groups.id));
create policy "members read membership" on public.group_members
for select to authenticated using(public.is_group_member(group_members.group_id));
create policy "members read expenses" on public.group_expenses
for select to authenticated using(public.is_group_member(group_expenses.group_id));
create policy "members read shares" on public.expense_shares
for select to authenticated using(
  exists(select 1 from public.group_expenses e
         where e.id=expense_shares.expense_id and public.is_group_member(e.group_id))
);

create policy "debt participants read debts" on public.personal_debts
for select to authenticated using(auth.uid() in (debtor_id,creditor_id));
create policy "debt participants read payments" on public.personal_debt_payments
for select to authenticated using(
  exists(select 1 from public.personal_debts d
         where d.id=personal_debt_payments.debt_id and auth.uid() in (d.debtor_id,d.creditor_id))
);

revoke all on function public.is_group_member_for_user(uuid,uuid) from public;
revoke all on function public.is_group_member(uuid) from public;
revoke all on function public.create_expense_group(text) from public;
revoke all on function public.create_group_invite(uuid,integer,integer) from public;
revoke all on function public.accept_group_invite(text) from public;
revoke all on function public.create_group_expense(uuid,text,bigint,uuid,text,jsonb) from public;
revoke all on function public.update_group_expense(uuid,text,bigint,uuid,text,jsonb) from public;
revoke all on function public.review_group_expense(uuid,boolean) from public;
revoke all on function public.create_personal_debt(uuid,uuid,bigint,text,date) from public;
revoke all on function public.record_personal_repayment(uuid,bigint,text) from public;

grant execute on function public.is_group_member(uuid) to authenticated;
grant execute on function public.create_expense_group(text) to authenticated;
grant execute on function public.create_group_invite(uuid,integer,integer) to authenticated;
grant execute on function public.accept_group_invite(text) to authenticated;
grant execute on function public.create_group_expense(uuid,text,bigint,uuid,text,jsonb) to authenticated;
grant execute on function public.update_group_expense(uuid,text,bigint,uuid,text,jsonb) to authenticated;
grant execute on function public.review_group_expense(uuid,boolean) to authenticated;
grant execute on function public.create_personal_debt(uuid,uuid,bigint,text,date) to authenticated;
grant execute on function public.record_personal_repayment(uuid,bigint,text) to authenticated;

-- Client-side table access is read-only; all financial writes go through validated RPCs.
revoke insert,update,delete on public.expense_groups,public.group_members,public.group_invites,
  public.group_expenses,public.expense_shares,public.personal_debts,public.personal_debt_payments
  from anon,authenticated;
grant select on public.expense_groups,public.group_members,public.group_expenses,
  public.expense_shares,public.personal_debts,public.personal_debt_payments to authenticated;
revoke all on public.group_invites from anon,authenticated;
grant select,insert,update on public.profiles to authenticated;

-- group_invites is intentionally not directly readable by clients.
