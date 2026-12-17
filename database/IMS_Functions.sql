-- IMS: 1 function definition(s).
-- Run in IMS1 (XEPDB1), following the order in README.md.

set define off
set sqlblanklines on
whenever sqlerror exit sql.sqlcode rollback

create or replace function f_discount (
    p_customer number
) return number
is
    v_discount number;
begin
    select nvl(max(discount), 0)
    into v_discount
    from ims_account
    where id = p_customer
    and role = 'CUSTOMER'
    and active = 1
    and discount_active = 1
    and trunc(sysdate) between trunc(discount_start) and trunc(discount_end);

    return v_discount;
end;
/
