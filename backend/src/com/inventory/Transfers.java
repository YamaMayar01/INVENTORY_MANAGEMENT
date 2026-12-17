package com.inventory;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import static com.inventory.Server.*;

class Transfers {
    static Object run(Connection db,User user,String action,Map<String,String> data) throws SQLException {
        staff(user);
        if (action.equals("list")) return rows(db,"""
            SELECT t.id,s.name source_shop,d.name destination_shop,p.name product,
                   l.quantity,p.unit,t.status,t.reason,t.notes,t.created_at,t.completed_at
            FROM IMS_TRANSFER t JOIN IMS_TRANSFER_DETAIL l ON l.transfer_id=t.id
            JOIN IMS_SHOP s ON s.id=t.from_shop_id JOIN IMS_SHOP d ON d.id=t.to_shop_id
            JOIN IMS_PRODUCT p ON p.id=l.product_id ORDER BY t.id DESC,p.name
            """);
        if (action.equals("add")) return add(db,user,data);
        long transfer = id(data,"id");
        if (action.equals("cancel")) {
            int changed = update(db,"UPDATE IMS_TRANSFER SET status='CANCELLED' WHERE id=? AND status='PENDING'",transfer);
            if (changed != 1) throw new Problem(409,"Only pending transfers can be cancelled.");
            return ok();
        }
        if (action.equals("complete")) return complete(db,user,transfer);
        return unknown();
    }

    static Object add(Connection db,User user,Map<String,String> data) throws SQLException {
        long from = id(data,"shop_id"), to = id(data,"target_shop");
        if (from == to) throw new Problem(400,"Choose two different locations.");
        one(db,"SELECT id FROM IMS_SHOP WHERE id=? AND active=1",from);
        one(db,"SELECT id FROM IMS_SHOP WHERE id=? AND active=1",to);
        Integer alarm = data.containsKey("stock_alarm") ? quantity(data,"stock_alarm",0) : null;
        String rawItems = data.get("items");
        if (rawItems == null) rawItems = id(data,"product_id") + "," + field(data,"quantity");
        var items = Orders.getItems(Map.of("items",rawItems),true);
        String reason = data.getOrDefault("reason", "").strip();
        String notes = data.getOrDefault("notes", "").strip();
        if (reason.length() > 120 || notes.length() > 400)
            throw new Problem(400, "Use up to 120 characters for the reason and 400 for notes.");
        long transfer = insert(db, """
            INSERT INTO IMS_TRANSFER(from_shop_id,to_shop_id,actor_id,reason,notes) VALUES(?,?,?,?,?)
            """, from, to, user.id(), reason, notes);
        for (var item : items.entrySet()) {
            long product = item.getKey();
            Inventory.lock(db,product);
            var count = Inventory.productQuantity(db, product, item.getValue()[1]);
            var available = number(one(db, """
                SELECT NVL((SELECT quantity FROM IMS_STOCK WHERE shop_id=? AND product_id=?),0) quantity
                FROM dual
                """, from, product), "quantity");
            if (count.compareTo(available) > 0)
                throw new Problem(409, "Transfer quantity exceeds available stock at the source.");
            update(db,"INSERT INTO IMS_TRANSFER_DETAIL(transfer_id,product_id,quantity,stock_alarm) VALUES(?,?,?,?)",transfer,product,count,alarm);
        }
        return Map.of("id",transfer);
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
            var batches = Batches.take(db,from,product,count,false);
            Batches.synchronize(db,to,product);
            Inventory.add(db,to,product,count);
            for (var batch : batches) {
                update(db,"""
                    INSERT INTO IMS_PRODUCT_BATCH(shop_id,product_id,supplier_id,purchase_order_id,received_at,
                                expiry_date,unit_cost,received_quantity,quantity)
                    SELECT ?,product_id,supplier_id,purchase_order_id,received_at,expiry_date,unit_cost,?,?
                    FROM IMS_PRODUCT_BATCH WHERE id=?
                    """,to,batch.quantity(),batch.quantity(),batch.id());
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
