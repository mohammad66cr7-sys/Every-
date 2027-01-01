-- Run after schema.sql in Supabase SQL Editor.
do $verify$
declare
  v_table text;
  v_tables text[] := array[
    'profiles','expense_groups','group_members','group_invites',
    'group_expenses','expense_shares','personal_debts','personal_debt_payments'
  ];
begin
  foreach v_table in array v_tables loop
    if to_regclass('public.'||v_table) is null then
      raise exception 'Missing table: %',v_table;
    end if;
    if not exists(
      select 1 from pg_class c
      join pg_namespace n on n.oid=c.relnamespace
      where n.nspname='public' and c.relname=v_table and c.relrowsecurity
    ) then
      raise exception 'RLS is not enabled on %',v_table;
    end if;
  end loop;

  if not has_function_privilege('authenticated','public.create_group_invite(uuid,integer,integer)','EXECUTE')
     or not has_function_privilege('authenticated','public.accept_group_invite(text)','EXECUTE')
     or not has_function_privilege('authenticated','public.create_group_expense(uuid,text,bigint,uuid,text,jsonb)','EXECUTE')
     or not has_function_privilege('authenticated','public.review_group_expense(uuid,boolean)','EXECUTE')
     or not has_function_privilege('authenticated','public.create_personal_debt(uuid,uuid,bigint,text,date)','EXECUTE')
     or not has_function_privilege('authenticated','public.record_personal_repayment(uuid,bigint,text)','EXECUTE') then
    raise exception 'One or more authenticated RPC grants are missing';
  end if;

  if has_table_privilege('authenticated','public.group_invites','SELECT')
     or has_table_privilege('authenticated','public.group_expenses','INSERT')
     or has_table_privilege('authenticated','public.expense_shares','INSERT')
     or has_table_privilege('authenticated','public.personal_debts','INSERT')
     or has_table_privilege('authenticated','public.personal_debt_payments','INSERT') then
    raise exception 'Unexpected direct table write/read grant found';
  end if;

  if has_function_privilege('authenticated','public.is_group_member_for_user(uuid,uuid)','EXECUTE') then
    raise exception 'Private membership helper must not be callable by clients';
  end if;
end;
$verify$;

select 'HAMKHARJ schema checks passed' as result;
