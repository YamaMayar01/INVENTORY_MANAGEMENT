-- IMS: 36 index definition(s).
-- Run in IMS1 (XEPDB1), following the order in README.md.
-- Run once in a fresh schema; do not rerun against installed data.

set define off
set sqlblanklines on
whenever sqlerror exit sql.sqlcode rollback

create index idx_account_name on ims_account (lower(name));

create index idx_account_parent on ims_account (parent_id);

create index idx_account_role_active on ims_account (role, active);

create unique index ims_single_warehouse on ims_shop (case when warehouse = 1 then 1 end);

create unique index ims_shop_unique_name on ims_shop (lower(trim(name)));

create index idx_category_parent on ims_category (parent_id);

create index idx_product_name on ims_product (lower(name));

create index idx_product_category on ims_product (category_id);

create index idx_product_supplier on ims_product (supplier_id);

create index idx_stock_product on ims_stock (product_id);

create index idx_order_customer on ims_orders (customer_id);

create index idx_order_supplier on ims_orders (supplier_id);

create index idx_order_actor on ims_orders (actor_id);

create index idx_order_shop_date on ims_orders (shop_id, created_at);

create index idx_order_kind_date on ims_orders (kind, created_at);

create index idx_order_due_date on ims_orders (due_date);

create index idx_order_received on ims_orders (received_at);

create unique index ims_order_purchase_request_uq on ims_orders (purchase_request_id);

create unique index ims_order_sale_request_uq on ims_orders (sale_request_id);

create index idx_line_product on ims_order_items (product_id);

create index idx_movement_product on ims_movement (product_id);

create index idx_movement_shop on ims_movement (shop_id);

create index idx_movement_target on ims_movement (target_shop);

create index idx_movement_actor on ims_movement (actor_id);

create index idx_movement_kind_date on ims_movement (kind, created_at);

create unique index ims_movement_req_uq on ims_movement (request_id);

create index idx_payment_order on ims_payment (order_id);

create index idx_payment_actor on ims_payment (actor_id);

create unique index ims_payment_req_uq on ims_payment (request_id);

create index idx_log_actor on ims_log (actor_id);

create index idx_log_date on ims_log (created_at);

create unique index ims_transfer_request_uq on ims_transfer (request_id);

create index ims_batch_fifo_ix on ims_product_batch (shop_id, product_id, received_at, id);

create unique index ims_expense_req_uq on ims_expense (request_id);

create unique index ims_sale_return_req_uq on ims_sale_return (request_id);

create unique index ims_supplier_return_req_uq on ims_supplier_return (request_id);
