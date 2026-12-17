-- IMS: 26 trigger definition(s).
-- Run in IMS1 (XEPDB1), following the order in README.md.

set define off
set sqlblanklines on
whenever sqlerror exit sql.sqlcode rollback

create or replace trigger tr_stock_date
before update on ims_stock
for each row
begin
    if not updating('UPDATED_AT') then
        :new.updated_at := sysdate;
    end if;
end;
/

create or replace trigger tr_customer_default
before insert on ims_account
for each row
begin
    if :new.role = 'CUSTOMER' then
        :new.discount := 0;
        :new.discount_active := 0;
        :new.discount_start := null;
        :new.discount_end := null;
    end if;
end;
/

create or replace trigger tr_root_protection
before delete or update on ims_account
for each row
begin
    if :old.role = 'ADMIN' and :old.parent_id is null then
        if deleting then
            raise_application_error(-20020, 'Cannot delete root admin');
        end if;

        if updating then
            if :new.active != 1
            or :new.role != 'ADMIN'
            or :new.parent_id is not null then
                raise_application_error(-20021, 'Root admin is protected');
            end if;
        end if;
    end if;
end;
/

create or replace trigger tr_movement_check
before insert or update on ims_movement
for each row
begin
    if :new.quantity <= 0 then
        raise_application_error(-20022, 'Invalid movement quantity');
    end if;

    if :new.kind not in ('TRANSFER', 'DAMAGE') then
        raise_application_error(-20023, 'Invalid movement type');
    end if;

    if :new.kind = 'TRANSFER'
    and (:new.target_shop is null or :new.shop_id = :new.target_shop) then
        raise_application_error(-20024, 'Invalid target shop');
    end if;
end;
/

create or replace trigger tr_order_check
before insert or update on ims_orders
for each row
begin
    if :new.total < 0
    or :new.paid < 0
    or :new.paid > :new.total
    or :new.discount < 0 then
        raise_application_error(-20025, 'Invalid order amount');
    end if;

    if :new.kind = 'PURCHASE' and :new.supplier_id is null then
        raise_application_error(-20026, 'Supplier required');
    end if;
end;
/

create or replace trigger tr_line_check
before insert or update on ims_order_items
for each row
begin
    if :new.quantity <= 0
    or :new.unit_price < 0
    or :new.unit_cost < 0 then
        raise_application_error(-20027, 'Invalid order line');
    end if;
end;
/

create or replace trigger tr_account_check
before insert or update on ims_account
for each row
begin
    if :new.active not in (0, 1)
    or :new.discount_active not in (0, 1) then
        raise_application_error(-20028, 'Invalid account status');
    end if;
end;
/

create or replace trigger ims_stock_integrity_guard
before insert or update of quantity, max_quantity, stock_alarm on ims_stock
for each row
begin
    if :new.max_quantity is not null and :new.max_quantity <= 0
    and (inserting or nvl(:old.max_quantity, -1) <> :new.max_quantity) then
        raise_application_error(-20082, 'Maximum Stock must be positive or NULL for Unlimited.');
    end if;

    if :new.max_quantity is not null
    and (:new.quantity > :new.max_quantity or :new.stock_alarm > :new.max_quantity)
    and (inserting or :new.quantity > :old.quantity
        or nvl(:new.max_quantity, -1) <> nvl(:old.max_quantity, -1)
        or nvl(:new.stock_alarm, -1) <> nvl(:old.stock_alarm, -1)) then
        raise_application_error(-20081, 'Stock quantity or low-stock alarm exceeds Maximum Stock.');
    end if;
end;
/

create or replace trigger ims_aud_account
after insert or update or delete on ims_account
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ID=' || :new.id;
            v_columns := 'ID,ROLE,PARENT_ID,NAME,USERNAME,PASSWORD,EMAIL,PHONE,ADDRESS,ACTIVE,DISCOUNT,' ||
                         'DISCOUNT_START,DISCOUNT_END,DISCOUNT_ACTIVE,MONTHLY_SALARY';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ID=' || :old.id;
            v_columns := 'ID,ROLE,PARENT_ID,NAME,USERNAME,PASSWORD,EMAIL,PHONE,ADDRESS,ACTIVE,DISCOUNT,' ||
                         'DISCOUNT_START,DISCOUNT_END,DISCOUNT_ACTIVE,MONTHLY_SALARY';
        else
            v_operation := 'UPDATE';
            v_key := 'ID=' || :new.id;

            if v_key <> ('ID=' || :old.id) then
                v_key := ('ID=' || :old.id) || ' -> ' || v_key;
            end if;

            if :old.id <> :new.id
            or (:old.id is null and :new.id is not null)
            or (:old.id is not null and :new.id is null) then
                v_columns := v_columns || 'ID,';
            end if;
            if :old.role <> :new.role
            or (:old.role is null and :new.role is not null)
            or (:old.role is not null and :new.role is null) then
                v_columns := v_columns || 'ROLE,';
            end if;
            if :old.parent_id <> :new.parent_id
            or (:old.parent_id is null and :new.parent_id is not null)
            or (:old.parent_id is not null and :new.parent_id is null) then
                v_columns := v_columns || 'PARENT_ID,';
            end if;
            if :old.name <> :new.name
            or (:old.name is null and :new.name is not null)
            or (:old.name is not null and :new.name is null) then
                v_columns := v_columns || 'NAME,';
            end if;
            if :old.username <> :new.username
            or (:old.username is null and :new.username is not null)
            or (:old.username is not null and :new.username is null) then
                v_columns := v_columns || 'USERNAME,';
            end if;
            if :old.password <> :new.password
            or (:old.password is null and :new.password is not null)
            or (:old.password is not null and :new.password is null) then
                v_columns := v_columns || 'PASSWORD,';
            end if;
            if :old.email <> :new.email
            or (:old.email is null and :new.email is not null)
            or (:old.email is not null and :new.email is null) then
                v_columns := v_columns || 'EMAIL,';
            end if;
            if :old.phone <> :new.phone
            or (:old.phone is null and :new.phone is not null)
            or (:old.phone is not null and :new.phone is null) then
                v_columns := v_columns || 'PHONE,';
            end if;
            if :old.address <> :new.address
            or (:old.address is null and :new.address is not null)
            or (:old.address is not null and :new.address is null) then
                v_columns := v_columns || 'ADDRESS,';
            end if;
            if :old.active <> :new.active
            or (:old.active is null and :new.active is not null)
            or (:old.active is not null and :new.active is null) then
                v_columns := v_columns || 'ACTIVE,';
            end if;
            if :old.discount <> :new.discount
            or (:old.discount is null and :new.discount is not null)
            or (:old.discount is not null and :new.discount is null) then
                v_columns := v_columns || 'DISCOUNT,';
            end if;
            if :old.discount_start <> :new.discount_start
            or (:old.discount_start is null and :new.discount_start is not null)
            or (:old.discount_start is not null and :new.discount_start is null) then
                v_columns := v_columns || 'DISCOUNT_START,';
            end if;
            if :old.discount_end <> :new.discount_end
            or (:old.discount_end is null and :new.discount_end is not null)
            or (:old.discount_end is not null and :new.discount_end is null) then
                v_columns := v_columns || 'DISCOUNT_END,';
            end if;
            if :old.discount_active <> :new.discount_active
            or (:old.discount_active is null and :new.discount_active is not null)
            or (:old.discount_active is not null and :new.discount_active is null) then
                v_columns := v_columns || 'DISCOUNT_ACTIVE,';
            end if;
            if :old.monthly_salary <> :new.monthly_salary
            or (:old.monthly_salary is null and :new.monthly_salary is not null)
            or (:old.monthly_salary is not null and :new.monthly_salary is null) then
                v_columns := v_columns || 'MONTHLY_SALARY,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_ACCOUNT ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_category
after insert or update or delete on ims_category
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ID=' || :new.id;
            v_columns := 'ID,NAME,PARENT_ID';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ID=' || :old.id;
            v_columns := 'ID,NAME,PARENT_ID';
        else
            v_operation := 'UPDATE';
            v_key := 'ID=' || :new.id;

            if v_key <> ('ID=' || :old.id) then
                v_key := ('ID=' || :old.id) || ' -> ' || v_key;
            end if;

            if :old.id <> :new.id
            or (:old.id is null and :new.id is not null)
            or (:old.id is not null and :new.id is null) then
                v_columns := v_columns || 'ID,';
            end if;
            if :old.name <> :new.name
            or (:old.name is null and :new.name is not null)
            or (:old.name is not null and :new.name is null) then
                v_columns := v_columns || 'NAME,';
            end if;
            if :old.parent_id <> :new.parent_id
            or (:old.parent_id is null and :new.parent_id is not null)
            or (:old.parent_id is not null and :new.parent_id is null) then
                v_columns := v_columns || 'PARENT_ID,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_CATEGORY ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_expense
after insert or update or delete on ims_expense
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ID=' || :new.id;
            v_columns := 'ID,SHOP_ID,ACTOR_ID,DESCRIPTION,AMOUNT,EXPENSE_DATE,REQUEST_ID';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ID=' || :old.id;
            v_columns := 'ID,SHOP_ID,ACTOR_ID,DESCRIPTION,AMOUNT,EXPENSE_DATE,REQUEST_ID';
        else
            v_operation := 'UPDATE';
            v_key := 'ID=' || :new.id;

            if v_key <> ('ID=' || :old.id) then
                v_key := ('ID=' || :old.id) || ' -> ' || v_key;
            end if;

            if :old.id <> :new.id
            or (:old.id is null and :new.id is not null)
            or (:old.id is not null and :new.id is null) then
                v_columns := v_columns || 'ID,';
            end if;
            if :old.shop_id <> :new.shop_id
            or (:old.shop_id is null and :new.shop_id is not null)
            or (:old.shop_id is not null and :new.shop_id is null) then
                v_columns := v_columns || 'SHOP_ID,';
            end if;
            if :old.actor_id <> :new.actor_id
            or (:old.actor_id is null and :new.actor_id is not null)
            or (:old.actor_id is not null and :new.actor_id is null) then
                v_columns := v_columns || 'ACTOR_ID,';
            end if;
            if :old.description <> :new.description
            or (:old.description is null and :new.description is not null)
            or (:old.description is not null and :new.description is null) then
                v_columns := v_columns || 'DESCRIPTION,';
            end if;
            if :old.amount <> :new.amount
            or (:old.amount is null and :new.amount is not null)
            or (:old.amount is not null and :new.amount is null) then
                v_columns := v_columns || 'AMOUNT,';
            end if;
            if :old.expense_date <> :new.expense_date
            or (:old.expense_date is null and :new.expense_date is not null)
            or (:old.expense_date is not null and :new.expense_date is null) then
                v_columns := v_columns || 'EXPENSE_DATE,';
            end if;
            if :old.request_id <> :new.request_id
            or (:old.request_id is null and :new.request_id is not null)
            or (:old.request_id is not null and :new.request_id is null) then
                v_columns := v_columns || 'REQUEST_ID,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_EXPENSE ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_movement
after insert or update or delete on ims_movement
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ID=' || :new.id;
            v_columns := 'ID,KIND,PRODUCT_ID,SHOP_ID,TARGET_SHOP,QUANTITY,ACTOR_ID,REASON,LOSS,CREATED_AT,' ||
                         'REQUEST_ID';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ID=' || :old.id;
            v_columns := 'ID,KIND,PRODUCT_ID,SHOP_ID,TARGET_SHOP,QUANTITY,ACTOR_ID,REASON,LOSS,CREATED_AT,' ||
                         'REQUEST_ID';
        else
            v_operation := 'UPDATE';
            v_key := 'ID=' || :new.id;

            if v_key <> ('ID=' || :old.id) then
                v_key := ('ID=' || :old.id) || ' -> ' || v_key;
            end if;

            if :old.id <> :new.id
            or (:old.id is null and :new.id is not null)
            or (:old.id is not null and :new.id is null) then
                v_columns := v_columns || 'ID,';
            end if;
            if :old.kind <> :new.kind
            or (:old.kind is null and :new.kind is not null)
            or (:old.kind is not null and :new.kind is null) then
                v_columns := v_columns || 'KIND,';
            end if;
            if :old.product_id <> :new.product_id
            or (:old.product_id is null and :new.product_id is not null)
            or (:old.product_id is not null and :new.product_id is null) then
                v_columns := v_columns || 'PRODUCT_ID,';
            end if;
            if :old.shop_id <> :new.shop_id
            or (:old.shop_id is null and :new.shop_id is not null)
            or (:old.shop_id is not null and :new.shop_id is null) then
                v_columns := v_columns || 'SHOP_ID,';
            end if;
            if :old.target_shop <> :new.target_shop
            or (:old.target_shop is null and :new.target_shop is not null)
            or (:old.target_shop is not null and :new.target_shop is null) then
                v_columns := v_columns || 'TARGET_SHOP,';
            end if;
            if :old.quantity <> :new.quantity
            or (:old.quantity is null and :new.quantity is not null)
            or (:old.quantity is not null and :new.quantity is null) then
                v_columns := v_columns || 'QUANTITY,';
            end if;
            if :old.actor_id <> :new.actor_id
            or (:old.actor_id is null and :new.actor_id is not null)
            or (:old.actor_id is not null and :new.actor_id is null) then
                v_columns := v_columns || 'ACTOR_ID,';
            end if;
            if :old.reason <> :new.reason
            or (:old.reason is null and :new.reason is not null)
            or (:old.reason is not null and :new.reason is null) then
                v_columns := v_columns || 'REASON,';
            end if;
            if :old.loss <> :new.loss
            or (:old.loss is null and :new.loss is not null)
            or (:old.loss is not null and :new.loss is null) then
                v_columns := v_columns || 'LOSS,';
            end if;
            if :old.created_at <> :new.created_at
            or (:old.created_at is null and :new.created_at is not null)
            or (:old.created_at is not null and :new.created_at is null) then
                v_columns := v_columns || 'CREATED_AT,';
            end if;
            if :old.request_id <> :new.request_id
            or (:old.request_id is null and :new.request_id is not null)
            or (:old.request_id is not null and :new.request_id is null) then
                v_columns := v_columns || 'REQUEST_ID,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_MOVEMENT ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_order_items
after insert or update or delete on ims_order_items
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ORDER_ID=' || :new.order_id || ', ' || 'PRODUCT_ID=' || :new.product_id;
            v_columns := 'ORDER_ID,PRODUCT_ID,QUANTITY,UNIT_PRICE,UNIT_COST,EXPIRY_DATE,SALE_PRICE,' ||
                         'FIFO_TOTAL,FIFO_QUOTE,PURCHASE_STOCK_ALARM,UNITS_PER_PACKAGE,ITEM_UNIT';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ORDER_ID=' || :old.order_id || ', ' || 'PRODUCT_ID=' || :old.product_id;
            v_columns := 'ORDER_ID,PRODUCT_ID,QUANTITY,UNIT_PRICE,UNIT_COST,EXPIRY_DATE,SALE_PRICE,' ||
                         'FIFO_TOTAL,FIFO_QUOTE,PURCHASE_STOCK_ALARM,UNITS_PER_PACKAGE,ITEM_UNIT';
        else
            v_operation := 'UPDATE';
            v_key := 'ORDER_ID=' || :new.order_id || ', ' || 'PRODUCT_ID=' || :new.product_id;

            if v_key <> ('ORDER_ID=' || :old.order_id || ', ' || 'PRODUCT_ID=' || :old.product_id) then
                v_key := ('ORDER_ID=' || :old.order_id || ', ' || 'PRODUCT_ID=' || :old.product_id) || ' -> ' || v_key;
            end if;

            if :old.order_id <> :new.order_id
            or (:old.order_id is null and :new.order_id is not null)
            or (:old.order_id is not null and :new.order_id is null) then
                v_columns := v_columns || 'ORDER_ID,';
            end if;
            if :old.product_id <> :new.product_id
            or (:old.product_id is null and :new.product_id is not null)
            or (:old.product_id is not null and :new.product_id is null) then
                v_columns := v_columns || 'PRODUCT_ID,';
            end if;
            if :old.quantity <> :new.quantity
            or (:old.quantity is null and :new.quantity is not null)
            or (:old.quantity is not null and :new.quantity is null) then
                v_columns := v_columns || 'QUANTITY,';
            end if;
            if :old.unit_price <> :new.unit_price
            or (:old.unit_price is null and :new.unit_price is not null)
            or (:old.unit_price is not null and :new.unit_price is null) then
                v_columns := v_columns || 'UNIT_PRICE,';
            end if;
            if :old.unit_cost <> :new.unit_cost
            or (:old.unit_cost is null and :new.unit_cost is not null)
            or (:old.unit_cost is not null and :new.unit_cost is null) then
                v_columns := v_columns || 'UNIT_COST,';
            end if;
            if :old.expiry_date <> :new.expiry_date
            or (:old.expiry_date is null and :new.expiry_date is not null)
            or (:old.expiry_date is not null and :new.expiry_date is null) then
                v_columns := v_columns || 'EXPIRY_DATE,';
            end if;
            if :old.sale_price <> :new.sale_price
            or (:old.sale_price is null and :new.sale_price is not null)
            or (:old.sale_price is not null and :new.sale_price is null) then
                v_columns := v_columns || 'SALE_PRICE,';
            end if;
            if :old.fifo_total <> :new.fifo_total
            or (:old.fifo_total is null and :new.fifo_total is not null)
            or (:old.fifo_total is not null and :new.fifo_total is null) then
                v_columns := v_columns || 'FIFO_TOTAL,';
            end if;
            if :old.fifo_quote <> :new.fifo_quote
            or (:old.fifo_quote is null and :new.fifo_quote is not null)
            or (:old.fifo_quote is not null and :new.fifo_quote is null) then
                v_columns := v_columns || 'FIFO_QUOTE,';
            end if;
            if :old.purchase_stock_alarm <> :new.purchase_stock_alarm
            or (:old.purchase_stock_alarm is null and :new.purchase_stock_alarm is not null)
            or (:old.purchase_stock_alarm is not null and :new.purchase_stock_alarm is null) then
                v_columns := v_columns || 'PURCHASE_STOCK_ALARM,';
            end if;
            if :old.units_per_package <> :new.units_per_package
            or (:old.units_per_package is null and :new.units_per_package is not null)
            or (:old.units_per_package is not null and :new.units_per_package is null) then
                v_columns := v_columns || 'UNITS_PER_PACKAGE,';
            end if;
            if :old.item_unit <> :new.item_unit
            or (:old.item_unit is null and :new.item_unit is not null)
            or (:old.item_unit is not null and :new.item_unit is null) then
                v_columns := v_columns || 'ITEM_UNIT,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_ORDER_ITEMS ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_orders
after insert or update or delete on ims_orders
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ID=' || :new.id;
            v_columns := 'ID,KIND,SHOP_ID,SUPPLIER_ID,CUSTOMER_ID,ACTOR_ID,CREATED_AT,RECEIVED_AT,TOTAL,' ||
                         'PAID,DISCOUNT,DUE_DATE,PAYMENT,CANCELLED_AT,PURCHASE_REQUEST_ID,SALE_REQUEST_ID,' ||
                         'POOLED_SALE';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ID=' || :old.id;
            v_columns := 'ID,KIND,SHOP_ID,SUPPLIER_ID,CUSTOMER_ID,ACTOR_ID,CREATED_AT,RECEIVED_AT,TOTAL,' ||
                         'PAID,DISCOUNT,DUE_DATE,PAYMENT,CANCELLED_AT,PURCHASE_REQUEST_ID,SALE_REQUEST_ID,' ||
                         'POOLED_SALE';
        else
            v_operation := 'UPDATE';
            v_key := 'ID=' || :new.id;

            if v_key <> ('ID=' || :old.id) then
                v_key := ('ID=' || :old.id) || ' -> ' || v_key;
            end if;

            if :old.id <> :new.id
            or (:old.id is null and :new.id is not null)
            or (:old.id is not null and :new.id is null) then
                v_columns := v_columns || 'ID,';
            end if;
            if :old.kind <> :new.kind
            or (:old.kind is null and :new.kind is not null)
            or (:old.kind is not null and :new.kind is null) then
                v_columns := v_columns || 'KIND,';
            end if;
            if :old.shop_id <> :new.shop_id
            or (:old.shop_id is null and :new.shop_id is not null)
            or (:old.shop_id is not null and :new.shop_id is null) then
                v_columns := v_columns || 'SHOP_ID,';
            end if;
            if :old.supplier_id <> :new.supplier_id
            or (:old.supplier_id is null and :new.supplier_id is not null)
            or (:old.supplier_id is not null and :new.supplier_id is null) then
                v_columns := v_columns || 'SUPPLIER_ID,';
            end if;
            if :old.customer_id <> :new.customer_id
            or (:old.customer_id is null and :new.customer_id is not null)
            or (:old.customer_id is not null and :new.customer_id is null) then
                v_columns := v_columns || 'CUSTOMER_ID,';
            end if;
            if :old.actor_id <> :new.actor_id
            or (:old.actor_id is null and :new.actor_id is not null)
            or (:old.actor_id is not null and :new.actor_id is null) then
                v_columns := v_columns || 'ACTOR_ID,';
            end if;
            if :old.created_at <> :new.created_at
            or (:old.created_at is null and :new.created_at is not null)
            or (:old.created_at is not null and :new.created_at is null) then
                v_columns := v_columns || 'CREATED_AT,';
            end if;
            if :old.received_at <> :new.received_at
            or (:old.received_at is null and :new.received_at is not null)
            or (:old.received_at is not null and :new.received_at is null) then
                v_columns := v_columns || 'RECEIVED_AT,';
            end if;
            if :old.total <> :new.total
            or (:old.total is null and :new.total is not null)
            or (:old.total is not null and :new.total is null) then
                v_columns := v_columns || 'TOTAL,';
            end if;
            if :old.paid <> :new.paid
            or (:old.paid is null and :new.paid is not null)
            or (:old.paid is not null and :new.paid is null) then
                v_columns := v_columns || 'PAID,';
            end if;
            if :old.discount <> :new.discount
            or (:old.discount is null and :new.discount is not null)
            or (:old.discount is not null and :new.discount is null) then
                v_columns := v_columns || 'DISCOUNT,';
            end if;
            if :old.due_date <> :new.due_date
            or (:old.due_date is null and :new.due_date is not null)
            or (:old.due_date is not null and :new.due_date is null) then
                v_columns := v_columns || 'DUE_DATE,';
            end if;
            if :old.payment <> :new.payment
            or (:old.payment is null and :new.payment is not null)
            or (:old.payment is not null and :new.payment is null) then
                v_columns := v_columns || 'PAYMENT,';
            end if;
            if :old.cancelled_at <> :new.cancelled_at
            or (:old.cancelled_at is null and :new.cancelled_at is not null)
            or (:old.cancelled_at is not null and :new.cancelled_at is null) then
                v_columns := v_columns || 'CANCELLED_AT,';
            end if;
            if :old.purchase_request_id <> :new.purchase_request_id
            or (:old.purchase_request_id is null and :new.purchase_request_id is not null)
            or (:old.purchase_request_id is not null and :new.purchase_request_id is null) then
                v_columns := v_columns || 'PURCHASE_REQUEST_ID,';
            end if;
            if :old.sale_request_id <> :new.sale_request_id
            or (:old.sale_request_id is null and :new.sale_request_id is not null)
            or (:old.sale_request_id is not null and :new.sale_request_id is null) then
                v_columns := v_columns || 'SALE_REQUEST_ID,';
            end if;
            if :old.pooled_sale <> :new.pooled_sale
            or (:old.pooled_sale is null and :new.pooled_sale is not null)
            or (:old.pooled_sale is not null and :new.pooled_sale is null) then
                v_columns := v_columns || 'POOLED_SALE,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_ORDERS ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_payment
after insert or update or delete on ims_payment
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ID=' || :new.id;
            v_columns := 'ID,ORDER_ID,AMOUNT,ACTOR_ID,CREATED_AT,REQUEST_ID';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ID=' || :old.id;
            v_columns := 'ID,ORDER_ID,AMOUNT,ACTOR_ID,CREATED_AT,REQUEST_ID';
        else
            v_operation := 'UPDATE';
            v_key := 'ID=' || :new.id;

            if v_key <> ('ID=' || :old.id) then
                v_key := ('ID=' || :old.id) || ' -> ' || v_key;
            end if;

            if :old.id <> :new.id
            or (:old.id is null and :new.id is not null)
            or (:old.id is not null and :new.id is null) then
                v_columns := v_columns || 'ID,';
            end if;
            if :old.order_id <> :new.order_id
            or (:old.order_id is null and :new.order_id is not null)
            or (:old.order_id is not null and :new.order_id is null) then
                v_columns := v_columns || 'ORDER_ID,';
            end if;
            if :old.amount <> :new.amount
            or (:old.amount is null and :new.amount is not null)
            or (:old.amount is not null and :new.amount is null) then
                v_columns := v_columns || 'AMOUNT,';
            end if;
            if :old.actor_id <> :new.actor_id
            or (:old.actor_id is null and :new.actor_id is not null)
            or (:old.actor_id is not null and :new.actor_id is null) then
                v_columns := v_columns || 'ACTOR_ID,';
            end if;
            if :old.created_at <> :new.created_at
            or (:old.created_at is null and :new.created_at is not null)
            or (:old.created_at is not null and :new.created_at is null) then
                v_columns := v_columns || 'CREATED_AT,';
            end if;
            if :old.request_id <> :new.request_id
            or (:old.request_id is null and :new.request_id is not null)
            or (:old.request_id is not null and :new.request_id is null) then
                v_columns := v_columns || 'REQUEST_ID,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_PAYMENT ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_payroll
after insert or update or delete on ims_payroll
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'EXPENSE_ID=' || :new.expense_id;
            v_columns := 'EXPENSE_ID,ACCOUNT_ID,SALARY_MONTH';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'EXPENSE_ID=' || :old.expense_id;
            v_columns := 'EXPENSE_ID,ACCOUNT_ID,SALARY_MONTH';
        else
            v_operation := 'UPDATE';
            v_key := 'EXPENSE_ID=' || :new.expense_id;

            if v_key <> ('EXPENSE_ID=' || :old.expense_id) then
                v_key := ('EXPENSE_ID=' || :old.expense_id) || ' -> ' || v_key;
            end if;

            if :old.expense_id <> :new.expense_id
            or (:old.expense_id is null and :new.expense_id is not null)
            or (:old.expense_id is not null and :new.expense_id is null) then
                v_columns := v_columns || 'EXPENSE_ID,';
            end if;
            if :old.account_id <> :new.account_id
            or (:old.account_id is null and :new.account_id is not null)
            or (:old.account_id is not null and :new.account_id is null) then
                v_columns := v_columns || 'ACCOUNT_ID,';
            end if;
            if :old.salary_month <> :new.salary_month
            or (:old.salary_month is null and :new.salary_month is not null)
            or (:old.salary_month is not null and :new.salary_month is null) then
                v_columns := v_columns || 'SALARY_MONTH,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_PAYROLL ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_product
after insert or update or delete on ims_product
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ID=' || :new.id;
            v_columns := 'UNIT,ID,NAME,CATEGORY_ID,SUPPLIER_ID,COST,PRICE,ALARM,ACTIVE';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ID=' || :old.id;
            v_columns := 'UNIT,ID,NAME,CATEGORY_ID,SUPPLIER_ID,COST,PRICE,ALARM,ACTIVE';
        else
            v_operation := 'UPDATE';
            v_key := 'ID=' || :new.id;

            if v_key <> ('ID=' || :old.id) then
                v_key := ('ID=' || :old.id) || ' -> ' || v_key;
            end if;

            if :old.unit <> :new.unit
            or (:old.unit is null and :new.unit is not null)
            or (:old.unit is not null and :new.unit is null) then
                v_columns := v_columns || 'UNIT,';
            end if;
            if :old.id <> :new.id
            or (:old.id is null and :new.id is not null)
            or (:old.id is not null and :new.id is null) then
                v_columns := v_columns || 'ID,';
            end if;
            if :old.name <> :new.name
            or (:old.name is null and :new.name is not null)
            or (:old.name is not null and :new.name is null) then
                v_columns := v_columns || 'NAME,';
            end if;
            if :old.category_id <> :new.category_id
            or (:old.category_id is null and :new.category_id is not null)
            or (:old.category_id is not null and :new.category_id is null) then
                v_columns := v_columns || 'CATEGORY_ID,';
            end if;
            if :old.supplier_id <> :new.supplier_id
            or (:old.supplier_id is null and :new.supplier_id is not null)
            or (:old.supplier_id is not null and :new.supplier_id is null) then
                v_columns := v_columns || 'SUPPLIER_ID,';
            end if;
            if :old.cost <> :new.cost
            or (:old.cost is null and :new.cost is not null)
            or (:old.cost is not null and :new.cost is null) then
                v_columns := v_columns || 'COST,';
            end if;
            if :old.price <> :new.price
            or (:old.price is null and :new.price is not null)
            or (:old.price is not null and :new.price is null) then
                v_columns := v_columns || 'PRICE,';
            end if;
            if :old.alarm <> :new.alarm
            or (:old.alarm is null and :new.alarm is not null)
            or (:old.alarm is not null and :new.alarm is null) then
                v_columns := v_columns || 'ALARM,';
            end if;
            if :old.active <> :new.active
            or (:old.active is null and :new.active is not null)
            or (:old.active is not null and :new.active is null) then
                v_columns := v_columns || 'ACTIVE,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_PRODUCT ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_product_batch
after insert or update or delete on ims_product_batch
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ID=' || :new.id;
            v_columns := 'ID,PRODUCT_ID,SHOP_ID,SUPPLIER_ID,PURCHASE_ORDER_ID,RECEIVED_AT,EXPIRY_DATE,' ||
                         'UNIT_COST,RECEIVED_QUANTITY,QUANTITY,SALE_PRICE,ARRIVED_AT,TRANSFER_ID,' ||
                         'SOURCE_BATCH_ID';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ID=' || :old.id;
            v_columns := 'ID,PRODUCT_ID,SHOP_ID,SUPPLIER_ID,PURCHASE_ORDER_ID,RECEIVED_AT,EXPIRY_DATE,' ||
                         'UNIT_COST,RECEIVED_QUANTITY,QUANTITY,SALE_PRICE,ARRIVED_AT,TRANSFER_ID,' ||
                         'SOURCE_BATCH_ID';
        else
            v_operation := 'UPDATE';
            v_key := 'ID=' || :new.id;

            if v_key <> ('ID=' || :old.id) then
                v_key := ('ID=' || :old.id) || ' -> ' || v_key;
            end if;

            if :old.id <> :new.id
            or (:old.id is null and :new.id is not null)
            or (:old.id is not null and :new.id is null) then
                v_columns := v_columns || 'ID,';
            end if;
            if :old.product_id <> :new.product_id
            or (:old.product_id is null and :new.product_id is not null)
            or (:old.product_id is not null and :new.product_id is null) then
                v_columns := v_columns || 'PRODUCT_ID,';
            end if;
            if :old.shop_id <> :new.shop_id
            or (:old.shop_id is null and :new.shop_id is not null)
            or (:old.shop_id is not null and :new.shop_id is null) then
                v_columns := v_columns || 'SHOP_ID,';
            end if;
            if :old.supplier_id <> :new.supplier_id
            or (:old.supplier_id is null and :new.supplier_id is not null)
            or (:old.supplier_id is not null and :new.supplier_id is null) then
                v_columns := v_columns || 'SUPPLIER_ID,';
            end if;
            if :old.purchase_order_id <> :new.purchase_order_id
            or (:old.purchase_order_id is null and :new.purchase_order_id is not null)
            or (:old.purchase_order_id is not null and :new.purchase_order_id is null) then
                v_columns := v_columns || 'PURCHASE_ORDER_ID,';
            end if;
            if :old.received_at <> :new.received_at
            or (:old.received_at is null and :new.received_at is not null)
            or (:old.received_at is not null and :new.received_at is null) then
                v_columns := v_columns || 'RECEIVED_AT,';
            end if;
            if :old.expiry_date <> :new.expiry_date
            or (:old.expiry_date is null and :new.expiry_date is not null)
            or (:old.expiry_date is not null and :new.expiry_date is null) then
                v_columns := v_columns || 'EXPIRY_DATE,';
            end if;
            if :old.unit_cost <> :new.unit_cost
            or (:old.unit_cost is null and :new.unit_cost is not null)
            or (:old.unit_cost is not null and :new.unit_cost is null) then
                v_columns := v_columns || 'UNIT_COST,';
            end if;
            if :old.received_quantity <> :new.received_quantity
            or (:old.received_quantity is null and :new.received_quantity is not null)
            or (:old.received_quantity is not null and :new.received_quantity is null) then
                v_columns := v_columns || 'RECEIVED_QUANTITY,';
            end if;
            if :old.quantity <> :new.quantity
            or (:old.quantity is null and :new.quantity is not null)
            or (:old.quantity is not null and :new.quantity is null) then
                v_columns := v_columns || 'QUANTITY,';
            end if;
            if :old.sale_price <> :new.sale_price
            or (:old.sale_price is null and :new.sale_price is not null)
            or (:old.sale_price is not null and :new.sale_price is null) then
                v_columns := v_columns || 'SALE_PRICE,';
            end if;
            if :old.arrived_at <> :new.arrived_at
            or (:old.arrived_at is null and :new.arrived_at is not null)
            or (:old.arrived_at is not null and :new.arrived_at is null) then
                v_columns := v_columns || 'ARRIVED_AT,';
            end if;
            if :old.transfer_id <> :new.transfer_id
            or (:old.transfer_id is null and :new.transfer_id is not null)
            or (:old.transfer_id is not null and :new.transfer_id is null) then
                v_columns := v_columns || 'TRANSFER_ID,';
            end if;
            if :old.source_batch_id <> :new.source_batch_id
            or (:old.source_batch_id is null and :new.source_batch_id is not null)
            or (:old.source_batch_id is not null and :new.source_batch_id is null) then
                v_columns := v_columns || 'SOURCE_BATCH_ID,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_PRODUCT_BATCH ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_sales_batch
after insert or update or delete on ims_sales_batch
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ORDER_ID=' || :new.order_id || ', ' || 'PRODUCT_ID=' || :new.product_id || ', ' || 'BATCH_ID=' || :new.batch_id;
            v_columns := 'ORDER_ID,PRODUCT_ID,BATCH_ID,QUANTITY,UNIT_COST,SALE_PRICE';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ORDER_ID=' || :old.order_id || ', ' || 'PRODUCT_ID=' || :old.product_id || ', ' || 'BATCH_ID=' || :old.batch_id;
            v_columns := 'ORDER_ID,PRODUCT_ID,BATCH_ID,QUANTITY,UNIT_COST,SALE_PRICE';
        else
            v_operation := 'UPDATE';
            v_key := 'ORDER_ID=' || :new.order_id || ', ' || 'PRODUCT_ID=' || :new.product_id || ', ' || 'BATCH_ID=' || :new.batch_id;

            if v_key <> ('ORDER_ID=' || :old.order_id || ', ' || 'PRODUCT_ID=' || :old.product_id || ', ' || 'BATCH_ID=' || :old.batch_id) then
                v_key := ('ORDER_ID=' || :old.order_id || ', ' || 'PRODUCT_ID=' || :old.product_id || ', ' || 'BATCH_ID=' || :old.batch_id) || ' -> ' || v_key;
            end if;

            if :old.order_id <> :new.order_id
            or (:old.order_id is null and :new.order_id is not null)
            or (:old.order_id is not null and :new.order_id is null) then
                v_columns := v_columns || 'ORDER_ID,';
            end if;
            if :old.product_id <> :new.product_id
            or (:old.product_id is null and :new.product_id is not null)
            or (:old.product_id is not null and :new.product_id is null) then
                v_columns := v_columns || 'PRODUCT_ID,';
            end if;
            if :old.batch_id <> :new.batch_id
            or (:old.batch_id is null and :new.batch_id is not null)
            or (:old.batch_id is not null and :new.batch_id is null) then
                v_columns := v_columns || 'BATCH_ID,';
            end if;
            if :old.quantity <> :new.quantity
            or (:old.quantity is null and :new.quantity is not null)
            or (:old.quantity is not null and :new.quantity is null) then
                v_columns := v_columns || 'QUANTITY,';
            end if;
            if :old.unit_cost <> :new.unit_cost
            or (:old.unit_cost is null and :new.unit_cost is not null)
            or (:old.unit_cost is not null and :new.unit_cost is null) then
                v_columns := v_columns || 'UNIT_COST,';
            end if;
            if :old.sale_price <> :new.sale_price
            or (:old.sale_price is null and :new.sale_price is not null)
            or (:old.sale_price is not null and :new.sale_price is null) then
                v_columns := v_columns || 'SALE_PRICE,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_SALES_BATCH ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_sale_return
after insert or update or delete on ims_sale_return
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ID=' || :new.id;
            v_columns := 'ID,ORDER_ID,PRODUCT_ID,BATCH_ID,SUPPLIER_ID,QUANTITY,REASON,STATUS,ACTOR_ID,' ||
                         'LOSS_ID,SENT_BY,SENT_AT,CREATED_AT,RESTOCKED,REQUEST_ID';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ID=' || :old.id;
            v_columns := 'ID,ORDER_ID,PRODUCT_ID,BATCH_ID,SUPPLIER_ID,QUANTITY,REASON,STATUS,ACTOR_ID,' ||
                         'LOSS_ID,SENT_BY,SENT_AT,CREATED_AT,RESTOCKED,REQUEST_ID';
        else
            v_operation := 'UPDATE';
            v_key := 'ID=' || :new.id;

            if v_key <> ('ID=' || :old.id) then
                v_key := ('ID=' || :old.id) || ' -> ' || v_key;
            end if;

            if :old.id <> :new.id
            or (:old.id is null and :new.id is not null)
            or (:old.id is not null and :new.id is null) then
                v_columns := v_columns || 'ID,';
            end if;
            if :old.order_id <> :new.order_id
            or (:old.order_id is null and :new.order_id is not null)
            or (:old.order_id is not null and :new.order_id is null) then
                v_columns := v_columns || 'ORDER_ID,';
            end if;
            if :old.product_id <> :new.product_id
            or (:old.product_id is null and :new.product_id is not null)
            or (:old.product_id is not null and :new.product_id is null) then
                v_columns := v_columns || 'PRODUCT_ID,';
            end if;
            if :old.batch_id <> :new.batch_id
            or (:old.batch_id is null and :new.batch_id is not null)
            or (:old.batch_id is not null and :new.batch_id is null) then
                v_columns := v_columns || 'BATCH_ID,';
            end if;
            if :old.supplier_id <> :new.supplier_id
            or (:old.supplier_id is null and :new.supplier_id is not null)
            or (:old.supplier_id is not null and :new.supplier_id is null) then
                v_columns := v_columns || 'SUPPLIER_ID,';
            end if;
            if :old.quantity <> :new.quantity
            or (:old.quantity is null and :new.quantity is not null)
            or (:old.quantity is not null and :new.quantity is null) then
                v_columns := v_columns || 'QUANTITY,';
            end if;
            if :old.reason <> :new.reason
            or (:old.reason is null and :new.reason is not null)
            or (:old.reason is not null and :new.reason is null) then
                v_columns := v_columns || 'REASON,';
            end if;
            if :old.status <> :new.status
            or (:old.status is null and :new.status is not null)
            or (:old.status is not null and :new.status is null) then
                v_columns := v_columns || 'STATUS,';
            end if;
            if :old.actor_id <> :new.actor_id
            or (:old.actor_id is null and :new.actor_id is not null)
            or (:old.actor_id is not null and :new.actor_id is null) then
                v_columns := v_columns || 'ACTOR_ID,';
            end if;
            if :old.loss_id <> :new.loss_id
            or (:old.loss_id is null and :new.loss_id is not null)
            or (:old.loss_id is not null and :new.loss_id is null) then
                v_columns := v_columns || 'LOSS_ID,';
            end if;
            if :old.sent_by <> :new.sent_by
            or (:old.sent_by is null and :new.sent_by is not null)
            or (:old.sent_by is not null and :new.sent_by is null) then
                v_columns := v_columns || 'SENT_BY,';
            end if;
            if :old.sent_at <> :new.sent_at
            or (:old.sent_at is null and :new.sent_at is not null)
            or (:old.sent_at is not null and :new.sent_at is null) then
                v_columns := v_columns || 'SENT_AT,';
            end if;
            if :old.created_at <> :new.created_at
            or (:old.created_at is null and :new.created_at is not null)
            or (:old.created_at is not null and :new.created_at is null) then
                v_columns := v_columns || 'CREATED_AT,';
            end if;
            if :old.restocked <> :new.restocked
            or (:old.restocked is null and :new.restocked is not null)
            or (:old.restocked is not null and :new.restocked is null) then
                v_columns := v_columns || 'RESTOCKED,';
            end if;
            if :old.request_id <> :new.request_id
            or (:old.request_id is null and :new.request_id is not null)
            or (:old.request_id is not null and :new.request_id is null) then
                v_columns := v_columns || 'REQUEST_ID,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_SALE_RETURN ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_shop
after insert or update or delete on ims_shop
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ID=' || :new.id;
            v_columns := 'ID,NAME,ADDRESS,ACTIVE,WAREHOUSE';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ID=' || :old.id;
            v_columns := 'ID,NAME,ADDRESS,ACTIVE,WAREHOUSE';
        else
            v_operation := 'UPDATE';
            v_key := 'ID=' || :new.id;

            if v_key <> ('ID=' || :old.id) then
                v_key := ('ID=' || :old.id) || ' -> ' || v_key;
            end if;

            if :old.id <> :new.id
            or (:old.id is null and :new.id is not null)
            or (:old.id is not null and :new.id is null) then
                v_columns := v_columns || 'ID,';
            end if;
            if :old.name <> :new.name
            or (:old.name is null and :new.name is not null)
            or (:old.name is not null and :new.name is null) then
                v_columns := v_columns || 'NAME,';
            end if;
            if :old.address <> :new.address
            or (:old.address is null and :new.address is not null)
            or (:old.address is not null and :new.address is null) then
                v_columns := v_columns || 'ADDRESS,';
            end if;
            if :old.active <> :new.active
            or (:old.active is null and :new.active is not null)
            or (:old.active is not null and :new.active is null) then
                v_columns := v_columns || 'ACTIVE,';
            end if;
            if :old.warehouse <> :new.warehouse
            or (:old.warehouse is null and :new.warehouse is not null)
            or (:old.warehouse is not null and :new.warehouse is null) then
                v_columns := v_columns || 'WAREHOUSE,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_SHOP ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_stock
after insert or update or delete on ims_stock
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'SHOP_ID=' || :new.shop_id || ', ' || 'PRODUCT_ID=' || :new.product_id;
            v_columns := 'SHOP_ID,PRODUCT_ID,QUANTITY,LOCATION,UPDATED_AT,MAX_QUANTITY,AVERAGE_COST,' ||
                         'STOCK_ALARM,LEGACY_WAREHOUSE_MAX';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'SHOP_ID=' || :old.shop_id || ', ' || 'PRODUCT_ID=' || :old.product_id;
            v_columns := 'SHOP_ID,PRODUCT_ID,QUANTITY,LOCATION,UPDATED_AT,MAX_QUANTITY,AVERAGE_COST,' ||
                         'STOCK_ALARM,LEGACY_WAREHOUSE_MAX';
        else
            v_operation := 'UPDATE';
            v_key := 'SHOP_ID=' || :new.shop_id || ', ' || 'PRODUCT_ID=' || :new.product_id;

            if v_key <> ('SHOP_ID=' || :old.shop_id || ', ' || 'PRODUCT_ID=' || :old.product_id) then
                v_key := ('SHOP_ID=' || :old.shop_id || ', ' || 'PRODUCT_ID=' || :old.product_id) || ' -> ' || v_key;
            end if;

            if :old.shop_id <> :new.shop_id
            or (:old.shop_id is null and :new.shop_id is not null)
            or (:old.shop_id is not null and :new.shop_id is null) then
                v_columns := v_columns || 'SHOP_ID,';
            end if;
            if :old.product_id <> :new.product_id
            or (:old.product_id is null and :new.product_id is not null)
            or (:old.product_id is not null and :new.product_id is null) then
                v_columns := v_columns || 'PRODUCT_ID,';
            end if;
            if :old.quantity <> :new.quantity
            or (:old.quantity is null and :new.quantity is not null)
            or (:old.quantity is not null and :new.quantity is null) then
                v_columns := v_columns || 'QUANTITY,';
            end if;
            if :old.location <> :new.location
            or (:old.location is null and :new.location is not null)
            or (:old.location is not null and :new.location is null) then
                v_columns := v_columns || 'LOCATION,';
            end if;
            if :old.updated_at <> :new.updated_at
            or (:old.updated_at is null and :new.updated_at is not null)
            or (:old.updated_at is not null and :new.updated_at is null) then
                v_columns := v_columns || 'UPDATED_AT,';
            end if;
            if :old.max_quantity <> :new.max_quantity
            or (:old.max_quantity is null and :new.max_quantity is not null)
            or (:old.max_quantity is not null and :new.max_quantity is null) then
                v_columns := v_columns || 'MAX_QUANTITY,';
            end if;
            if :old.average_cost <> :new.average_cost
            or (:old.average_cost is null and :new.average_cost is not null)
            or (:old.average_cost is not null and :new.average_cost is null) then
                v_columns := v_columns || 'AVERAGE_COST,';
            end if;
            if :old.stock_alarm <> :new.stock_alarm
            or (:old.stock_alarm is null and :new.stock_alarm is not null)
            or (:old.stock_alarm is not null and :new.stock_alarm is null) then
                v_columns := v_columns || 'STOCK_ALARM,';
            end if;
            if :old.legacy_warehouse_max <> :new.legacy_warehouse_max
            or (:old.legacy_warehouse_max is null and :new.legacy_warehouse_max is not null)
            or (:old.legacy_warehouse_max is not null and :new.legacy_warehouse_max is null) then
                v_columns := v_columns || 'LEGACY_WAREHOUSE_MAX,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_STOCK ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_supplier
after insert or update or delete on ims_supplier
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ID=' || :new.id;
            v_columns := 'ID,NAME,PHONE,EMAIL,ADDRESS';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ID=' || :old.id;
            v_columns := 'ID,NAME,PHONE,EMAIL,ADDRESS';
        else
            v_operation := 'UPDATE';
            v_key := 'ID=' || :new.id;

            if v_key <> ('ID=' || :old.id) then
                v_key := ('ID=' || :old.id) || ' -> ' || v_key;
            end if;

            if :old.id <> :new.id
            or (:old.id is null and :new.id is not null)
            or (:old.id is not null and :new.id is null) then
                v_columns := v_columns || 'ID,';
            end if;
            if :old.name <> :new.name
            or (:old.name is null and :new.name is not null)
            or (:old.name is not null and :new.name is null) then
                v_columns := v_columns || 'NAME,';
            end if;
            if :old.phone <> :new.phone
            or (:old.phone is null and :new.phone is not null)
            or (:old.phone is not null and :new.phone is null) then
                v_columns := v_columns || 'PHONE,';
            end if;
            if :old.email <> :new.email
            or (:old.email is null and :new.email is not null)
            or (:old.email is not null and :new.email is null) then
                v_columns := v_columns || 'EMAIL,';
            end if;
            if :old.address <> :new.address
            or (:old.address is null and :new.address is not null)
            or (:old.address is not null and :new.address is null) then
                v_columns := v_columns || 'ADDRESS,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_SUPPLIER ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_supplier_return
after insert or update or delete on ims_supplier_return
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ID=' || :new.id;
            v_columns := 'ID,BATCH_ID,SUPPLIER_ID,QUANTITY,UNIT_COST,REASON,ACTOR_ID,RETURNED_AT,' ||
                         'REQUEST_ID';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ID=' || :old.id;
            v_columns := 'ID,BATCH_ID,SUPPLIER_ID,QUANTITY,UNIT_COST,REASON,ACTOR_ID,RETURNED_AT,' ||
                         'REQUEST_ID';
        else
            v_operation := 'UPDATE';
            v_key := 'ID=' || :new.id;

            if v_key <> ('ID=' || :old.id) then
                v_key := ('ID=' || :old.id) || ' -> ' || v_key;
            end if;

            if :old.id <> :new.id
            or (:old.id is null and :new.id is not null)
            or (:old.id is not null and :new.id is null) then
                v_columns := v_columns || 'ID,';
            end if;
            if :old.batch_id <> :new.batch_id
            or (:old.batch_id is null and :new.batch_id is not null)
            or (:old.batch_id is not null and :new.batch_id is null) then
                v_columns := v_columns || 'BATCH_ID,';
            end if;
            if :old.supplier_id <> :new.supplier_id
            or (:old.supplier_id is null and :new.supplier_id is not null)
            or (:old.supplier_id is not null and :new.supplier_id is null) then
                v_columns := v_columns || 'SUPPLIER_ID,';
            end if;
            if :old.quantity <> :new.quantity
            or (:old.quantity is null and :new.quantity is not null)
            or (:old.quantity is not null and :new.quantity is null) then
                v_columns := v_columns || 'QUANTITY,';
            end if;
            if :old.unit_cost <> :new.unit_cost
            or (:old.unit_cost is null and :new.unit_cost is not null)
            or (:old.unit_cost is not null and :new.unit_cost is null) then
                v_columns := v_columns || 'UNIT_COST,';
            end if;
            if :old.reason <> :new.reason
            or (:old.reason is null and :new.reason is not null)
            or (:old.reason is not null and :new.reason is null) then
                v_columns := v_columns || 'REASON,';
            end if;
            if :old.actor_id <> :new.actor_id
            or (:old.actor_id is null and :new.actor_id is not null)
            or (:old.actor_id is not null and :new.actor_id is null) then
                v_columns := v_columns || 'ACTOR_ID,';
            end if;
            if :old.returned_at <> :new.returned_at
            or (:old.returned_at is null and :new.returned_at is not null)
            or (:old.returned_at is not null and :new.returned_at is null) then
                v_columns := v_columns || 'RETURNED_AT,';
            end if;
            if :old.request_id <> :new.request_id
            or (:old.request_id is null and :new.request_id is not null)
            or (:old.request_id is not null and :new.request_id is null) then
                v_columns := v_columns || 'REQUEST_ID,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_SUPPLIER_RETURN ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_transfer
after insert or update or delete on ims_transfer
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'ID=' || :new.id;
            v_columns := 'ID,FROM_SHOP_ID,TO_SHOP_ID,ACTOR_ID,STATUS,CREATED_AT,COMPLETED_AT,REASON,NOTES,' ||
                         'REQUEST_ID';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'ID=' || :old.id;
            v_columns := 'ID,FROM_SHOP_ID,TO_SHOP_ID,ACTOR_ID,STATUS,CREATED_AT,COMPLETED_AT,REASON,NOTES,' ||
                         'REQUEST_ID';
        else
            v_operation := 'UPDATE';
            v_key := 'ID=' || :new.id;

            if v_key <> ('ID=' || :old.id) then
                v_key := ('ID=' || :old.id) || ' -> ' || v_key;
            end if;

            if :old.id <> :new.id
            or (:old.id is null and :new.id is not null)
            or (:old.id is not null and :new.id is null) then
                v_columns := v_columns || 'ID,';
            end if;
            if :old.from_shop_id <> :new.from_shop_id
            or (:old.from_shop_id is null and :new.from_shop_id is not null)
            or (:old.from_shop_id is not null and :new.from_shop_id is null) then
                v_columns := v_columns || 'FROM_SHOP_ID,';
            end if;
            if :old.to_shop_id <> :new.to_shop_id
            or (:old.to_shop_id is null and :new.to_shop_id is not null)
            or (:old.to_shop_id is not null and :new.to_shop_id is null) then
                v_columns := v_columns || 'TO_SHOP_ID,';
            end if;
            if :old.actor_id <> :new.actor_id
            or (:old.actor_id is null and :new.actor_id is not null)
            or (:old.actor_id is not null and :new.actor_id is null) then
                v_columns := v_columns || 'ACTOR_ID,';
            end if;
            if :old.status <> :new.status
            or (:old.status is null and :new.status is not null)
            or (:old.status is not null and :new.status is null) then
                v_columns := v_columns || 'STATUS,';
            end if;
            if :old.created_at <> :new.created_at
            or (:old.created_at is null and :new.created_at is not null)
            or (:old.created_at is not null and :new.created_at is null) then
                v_columns := v_columns || 'CREATED_AT,';
            end if;
            if :old.completed_at <> :new.completed_at
            or (:old.completed_at is null and :new.completed_at is not null)
            or (:old.completed_at is not null and :new.completed_at is null) then
                v_columns := v_columns || 'COMPLETED_AT,';
            end if;
            if :old.reason <> :new.reason
            or (:old.reason is null and :new.reason is not null)
            or (:old.reason is not null and :new.reason is null) then
                v_columns := v_columns || 'REASON,';
            end if;
            if :old.notes <> :new.notes
            or (:old.notes is null and :new.notes is not null)
            or (:old.notes is not null and :new.notes is null) then
                v_columns := v_columns || 'NOTES,';
            end if;
            if :old.request_id <> :new.request_id
            or (:old.request_id is null and :new.request_id is not null)
            or (:old.request_id is not null and :new.request_id is null) then
                v_columns := v_columns || 'REQUEST_ID,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_TRANSFER ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/

create or replace trigger ims_aud_transfer_detail
after insert or update or delete on ims_transfer_detail
for each row
declare
    v_action varchar2(100) := sys_context('USERENV', 'ACTION');
    v_actor number;
    v_operation varchar2(6);
    v_key varchar2(250);
    v_columns varchar2(1000);
begin
    if sys_context('USERENV', 'MODULE') = 'IMS'
    and sys_context('USERENV', 'CLIENT_IDENTIFIER') is not null then
        v_actor := to_number(sys_context('USERENV', 'CLIENT_IDENTIFIER'));

        if inserting then
            v_operation := 'INSERT';
            v_key := 'TRANSFER_ID=' || :new.transfer_id || ', ' || 'PRODUCT_ID=' || :new.product_id;
            v_columns := 'TRANSFER_ID,PRODUCT_ID,QUANTITY,STOCK_ALARM,ITEM_UNIT';
        elsif deleting then
            v_operation := 'DELETE';
            v_key := 'TRANSFER_ID=' || :old.transfer_id || ', ' || 'PRODUCT_ID=' || :old.product_id;
            v_columns := 'TRANSFER_ID,PRODUCT_ID,QUANTITY,STOCK_ALARM,ITEM_UNIT';
        else
            v_operation := 'UPDATE';
            v_key := 'TRANSFER_ID=' || :new.transfer_id || ', ' || 'PRODUCT_ID=' || :new.product_id;

            if v_key <> ('TRANSFER_ID=' || :old.transfer_id || ', ' || 'PRODUCT_ID=' || :old.product_id) then
                v_key := ('TRANSFER_ID=' || :old.transfer_id || ', ' || 'PRODUCT_ID=' || :old.product_id) || ' -> ' || v_key;
            end if;

            if :old.transfer_id <> :new.transfer_id
            or (:old.transfer_id is null and :new.transfer_id is not null)
            or (:old.transfer_id is not null and :new.transfer_id is null) then
                v_columns := v_columns || 'TRANSFER_ID,';
            end if;
            if :old.product_id <> :new.product_id
            or (:old.product_id is null and :new.product_id is not null)
            or (:old.product_id is not null and :new.product_id is null) then
                v_columns := v_columns || 'PRODUCT_ID,';
            end if;
            if :old.quantity <> :new.quantity
            or (:old.quantity is null and :new.quantity is not null)
            or (:old.quantity is not null and :new.quantity is null) then
                v_columns := v_columns || 'QUANTITY,';
            end if;
            if :old.stock_alarm <> :new.stock_alarm
            or (:old.stock_alarm is null and :new.stock_alarm is not null)
            or (:old.stock_alarm is not null and :new.stock_alarm is null) then
                v_columns := v_columns || 'STOCK_ALARM,';
            end if;
            if :old.item_unit <> :new.item_unit
            or (:old.item_unit is null and :new.item_unit is not null)
            or (:old.item_unit is not null and :new.item_unit is null) then
                v_columns := v_columns || 'ITEM_UNIT,';
            end if;
        end if;

        if v_columns is not null then
            insert into ims_log (actor_id, action, details)
            values (v_actor, v_action, 'IMS_TRANSFER_DETAIL ' || v_operation || ' | ROW ' || v_key
                    || ' | COLUMNS ' || rtrim(v_columns, ','));
        end if;
    end if;
end;
/
