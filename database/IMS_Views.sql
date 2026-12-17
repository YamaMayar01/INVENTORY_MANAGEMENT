-- IMS: 3 view definition(s).
-- Run in IMS1 (XEPDB1), following the order in README.md.

set define off
set sqlblanklines on
whenever sqlerror exit sql.sqlcode rollback

create or replace view v_damaged_products as
select m.id,
       m.product_id,
       p.name as product_name,
       m.shop_id,
       sh.name as shop_name,
       m.quantity,
       m.reason,
       m.loss,
       m.actor_id,
       a.name as reported_by,
       m.created_at
from ims_movement m
join ims_product p on m.product_id = p.id
join ims_shop sh on m.shop_id = sh.id
join ims_account a on m.actor_id = a.id
where m.kind = 'DAMAGE';

create or replace view ims_purchase_order as
select o.*, case when cancelled_at is not null then 'CANCELLED' when received_at is not null then 'RECEIVED' else 'PENDING' end status
from ims_orders o where kind='PURCHASE';

create or replace view ims_sales_order as
select o.*, case when cancelled_at is not null then 'CANCELLED' when received_at is not null then 'COMPLETED' else 'PENDING' end status
from ims_orders o where kind='SALE';
