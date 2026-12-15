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
}
