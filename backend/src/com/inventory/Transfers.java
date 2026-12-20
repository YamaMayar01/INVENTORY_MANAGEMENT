package com.inventory;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import static com.inventory.Server.*;

class Transfers {
    static void installSchema(Connection db) throws SQLException {
        Orders.installDdl(db,"ALTER TABLE IMS_TRANSFER ADD (REQUEST_ID VARCHAR2(36))");
        Orders.installDdl(db,"CREATE UNIQUE INDEX IMS_TRANSFER_REQUEST_UQ ON IMS_TRANSFER(REQUEST_ID)");
        Orders.installDdl(db,"ALTER TABLE IMS_TRANSFER_DETAIL ADD (ITEM_UNIT VARCHAR2(10))");
        Orders.installDdl(db,"ALTER TABLE IMS_ORDER_ITEMS ADD (ITEM_UNIT VARCHAR2(10))");
        Orders.installDdl(db,"ALTER TABLE IMS_PRODUCT_BATCH ADD (ARRIVED_AT TIMESTAMP)");
        Orders.installDdl(db,"ALTER TABLE IMS_PRODUCT_BATCH ADD (TRANSFER_ID REFERENCES IMS_TRANSFER(id))");
        Orders.installDdl(db,"ALTER TABLE IMS_PRODUCT_BATCH ADD (SOURCE_BATCH_ID REFERENCES IMS_PRODUCT_BATCH(id))");
        Orders.installDdl(db,"ALTER TABLE IMS_ORDERS ADD (SALE_REQUEST_ID VARCHAR2(36))");
        Orders.installDdl(db,"CREATE UNIQUE INDEX IMS_ORDER_SALE_REQUEST_UQ ON IMS_ORDERS(SALE_REQUEST_ID)");
        Orders.installDdl(db,"ALTER TABLE IMS_ORDERS ADD (POOLED_SALE NUMBER(1))");
    }

    static Object run(Connection db,User user,String action,Map<String,String> data) throws SQLException {
        staff(user);
        if (action.equals("list")) return rows(db,"""
            SELECT t.id,s.name source_shop,d.name destination_shop,
                   (SELECT COUNT(*) FROM IMS_TRANSFER_DETAIL l WHERE l.transfer_id=t.id) item_count,
                   t.status,t.reason,t.notes,a.name created_by,t.created_at,t.completed_at
            FROM IMS_TRANSFER t
            JOIN IMS_SHOP s ON s.id=t.from_shop_id JOIN IMS_SHOP d ON d.id=t.to_shop_id
            JOIN IMS_ACCOUNT a ON a.id=t.actor_id ORDER BY t.id DESC
            """);
        if (action.equals("add")) return add(db,user,data);
        long transfer = id(data,"id");
        if (action.equals("detail")) return Map.of(
            "transfer",one(db,"""
                SELECT t.id,s.name source_shop,d.name destination_shop,a.name created_by,
                       t.reason,t.notes,t.status,t.created_at,t.completed_at
                FROM IMS_TRANSFER t JOIN IMS_SHOP s ON s.id=t.from_shop_id
                JOIN IMS_SHOP d ON d.id=t.to_shop_id JOIN IMS_ACCOUNT a ON a.id=t.actor_id
                WHERE t.id=?
                """,transfer),
            "items",rows(db,"""
                SELECT p.id product_id,p.name product,l.quantity,COALESCE(l.item_unit,p.unit) unit,l.stock_alarm
                FROM IMS_TRANSFER_DETAIL l JOIN IMS_PRODUCT p ON p.id=l.product_id
                WHERE l.transfer_id=? ORDER BY p.name,p.id
                """,transfer),
            "batch_allocations",rows(db,"""
                SELECT b.source_batch_id,b.id destination_batch_id,p.name product,b.received_quantity quantity,p.unit,
                       v.name supplier,b.purchase_order_id,b.unit_cost,b.sale_price,b.expiry_date,b.arrived_at
                FROM IMS_PRODUCT_BATCH b JOIN IMS_PRODUCT p ON p.id=b.product_id
                LEFT JOIN IMS_SUPPLIER v ON v.id=b.supplier_id
                WHERE b.transfer_id=? ORDER BY b.id
                """,transfer));
        if (action.equals("cancel")) {
            int changed = update(db,"UPDATE IMS_TRANSFER SET status='CANCELLED' WHERE id=? AND status='PENDING'",transfer);
            if (changed != 1) throw new Problem(409,"Only pending transfers can be cancelled.");
            return ok();
        }
        if (action.equals("complete")) return complete(db,user,transfer);
        return unknown();
    }

    static Object add(Connection db,User user,Map<String,String> data) throws SQLException {
        String request = data.containsKey("request_id") ? java.util.UUID.fromString(field(data,"request_id")).toString() : null;
        if (request != null) {
            var existing = findRequest(db,user,request);
            if (existing != null) return existing;
        }
        long from = id(data,"shop_id"), to = id(data,"target_shop");
        if (from == to) throw new Problem(400,"Choose two different locations.");
        one(db,"SELECT id FROM IMS_SHOP WHERE id=? AND active=1",from);
        one(db,"SELECT id FROM IMS_SHOP WHERE id=? AND active=1",to);
        String alarm = data.get("stock_alarm");
        String rawItems = data.get("items");
        if (rawItems == null) rawItems = id(data,"product_id") + "," + field(data,"quantity");
        var items = transferItems(rawItems);
        String reason = data.getOrDefault("reason", "").strip();
        String notes = data.getOrDefault("notes", "").strip();
        if (reason.length() > 120 || notes.length() > 400)
            throw new Problem(400, "Use up to 120 characters for the reason and 400 for notes.");
        long transfer;
        try {
            transfer = insert(db, """
                INSERT INTO IMS_TRANSFER(from_shop_id,to_shop_id,actor_id,reason,notes,request_id)
                VALUES(?,?,?,?,?,?)
                """,from,to,user.id(),reason,notes,request);
        } catch (SQLException error) {
            if (request == null || error.getErrorCode()!=1) throw error;
            var existing = findRequest(db,user,request);
            if (existing == null) throw error;
            return existing;
        }
        for (var item : items.entrySet()) {
            long product = item.getKey();
            Inventory.lock(db,product);
            String unit = (String) one(db,"SELECT unit FROM IMS_PRODUCT WHERE id=? AND active=1",product).get("unit");
            var count = java.math.BigDecimal.ZERO;
            for (String quantity : item.getValue()) count=count.add(Inventory.productQuantity(unit,quantity));
            count=Inventory.productQuantity(unit,count.toPlainString());
            var available = number(one(db, """
                SELECT NVL((SELECT quantity FROM IMS_STOCK WHERE shop_id=? AND product_id=?),0) quantity
                FROM dual
                """, from, product), "quantity");
            if (count.compareTo(available) > 0)
                throw new Problem(409, "Transfer quantity exceeds available stock at the source.");
            String alarmKey = "alarm_" + product;
            var itemAlarm = Inventory.stockLimit(unit,data.getOrDefault(alarmKey,alarm));
            Inventory.checkTransferCapacity(db,to,product,count,itemAlarm);
            update(db,"INSERT INTO IMS_TRANSFER_DETAIL(transfer_id,product_id,quantity,stock_alarm,item_unit) VALUES(?,?,?,?,?)",
                transfer,product,count,itemAlarm,unit);
        }
        return Map.of("id",transfer);
    }

    static Map<Long,java.util.List<String>> transferItems(String raw) {
        String[] lines=raw.split("\\R");
        if (lines.length>100) throw new Problem(400,"Maximum 100 transfer lines.");
        Map<Long,java.util.List<String>> items=new java.util.TreeMap<>();
        for (String line : lines) {
            String[] parts=line.strip().split(",",-1);
            if (parts.length!=2) throw new Problem(400,"Check transfer items.");
            long product=id(Map.of("product_id",parts[0]),"product_id");
            items.computeIfAbsent(product,key->new java.util.ArrayList<>()).add(parts[1]);
        }
        return items;
    }

    private static Map<String,Object> findRequest(Connection db,User user,String request) throws SQLException {
        var existing = rows(db,"SELECT id FROM IMS_TRANSFER WHERE actor_id=? AND request_id=?",user.id(),request);
        return existing.isEmpty() ? null : existing.get(0);
    }

    static Object complete(Connection db,User user,long transfer) throws SQLException {
        var header = one(db,"SELECT status,from_shop_id,to_shop_id FROM IMS_TRANSFER WHERE id=? FOR UPDATE",transfer);
        if (!"PENDING".equals(header.get("status"))) throw new Problem(409,"Only pending transfers can be completed.");
        long from = number(header,"from_shop_id").longValueExact();
        long to = number(header,"to_shop_id").longValueExact();
        var lines = rows(db,"SELECT product_id,quantity,stock_alarm FROM IMS_TRANSFER_DETAIL WHERE transfer_id=? ORDER BY product_id",transfer);
        for (var line : lines) Inventory.lock(db,number(line,"product_id").longValueExact());
        Inventory.lockActiveShop(db,Math.min(from,to));
        Inventory.lockActiveShop(db,Math.max(from,to));
        for (var line : lines) {
            long product = number(line,"product_id").longValueExact();
            var count = number(line,"quantity");
            var alarm=line.get("stock_alarm")==null ? null : number(line,"stock_alarm");
            Inventory.checkTransferCapacity(db,to,product,count,alarm);
            var batches = Batches.take(db,from,product,count,false);
            Batches.synchronize(db,to,product);
            Inventory.add(db,to,product,count);
            for (var batch : batches) {
                update(db,"""
                    INSERT INTO IMS_PRODUCT_BATCH(shop_id,product_id,supplier_id,purchase_order_id,received_at,
                                expiry_date,unit_cost,received_quantity,quantity,sale_price,arrived_at,transfer_id,source_batch_id)
                    SELECT ?,product_id,supplier_id,purchase_order_id,received_at,expiry_date,unit_cost,?,?,sale_price,
                           SYSTIMESTAMP,?,id
                    FROM IMS_PRODUCT_BATCH WHERE id=?
                    """,to,batch.quantity(),batch.quantity(),transfer,batch.id());
            }
            if (line.get("stock_alarm") != null)
                update(db,"UPDATE IMS_STOCK SET stock_alarm=? WHERE shop_id=? AND product_id=?",line.get("stock_alarm"),to,product);
            update(db,"INSERT INTO IMS_MOVEMENT(kind,product_id,shop_id,target_shop,quantity,actor_id,reason) VALUES('TRANSFER',?,?,?,?,?,?)",
                    product,from,to,count,user.id(),"Transfer #" + transfer);
        }
        update(db,"UPDATE IMS_TRANSFER SET status='COMPLETED',completed_at=SYSDATE WHERE id=?",transfer);
        return ok();
    }
}
