package com.inventory;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;

import static com.inventory.Server.*;

final class SupplierReturns {
    static Object run(Connection db, User user, String action, Map<String, String> data) throws SQLException {
        staff(user);
        return switch (action) {
            case "list" -> rows(db, """
                SELECT r.id, s.name source_location, p.name product, v.name supplier,
                       r.batch_id, b.purchase_order_id, r.quantity, p.unit, r.unit_cost,
                       r.reason, a.name recorded_by, r.returned_at
                FROM IMS_SUPPLIER_RETURN r
                JOIN IMS_PRODUCT_BATCH b ON b.id=r.batch_id
                JOIN IMS_PRODUCT p ON p.id=b.product_id
                JOIN IMS_SHOP s ON s.id=b.shop_id
                JOIN IMS_SUPPLIER v ON v.id=r.supplier_id
                JOIN IMS_ACCOUNT a ON a.id=r.actor_id
                ORDER BY r.id DESC
                """);
            case "options" -> rows(db, """
                SELECT b.id, b.shop_id, p.name product, p.unit, v.name supplier,
                       b.purchase_order_id, b.quantity
                FROM IMS_PRODUCT_BATCH b
                JOIN IMS_PRODUCT p ON p.id=b.product_id
                JOIN IMS_SHOP s ON s.id=b.shop_id AND s.active=1
                JOIN IMS_SUPPLIER v ON v.id=b.supplier_id
                WHERE b.quantity>0
                ORDER BY p.name, b.received_at, b.id
                """);
            case "add" -> record(db, user, data);
            default -> unknown();
        };
    }

    private static Object record(Connection db, User user, Map<String, String> data) throws SQLException {
        String request=Integrity.requestId(data);
        if (Integrity.alreadyRecorded(db,Integrity.Entry.SUPPLIER_RETURN,user.id(),request)) return ok();
        long shop = id(data, "shop_id");
        long batch = id(data, "batch_id");
        String reason = field(data, "reason");
        if (reason.length() > 400) throw new Problem(400, "Use up to 400 characters for the return reason.");

        var selected = one(db, "SELECT product_id FROM IMS_PRODUCT_BATCH WHERE id=? AND shop_id=?", batch, shop);
        long product = number(selected, "product_id").longValueExact();
        Inventory.lock(db, product);
        Inventory.lockActiveShop(db, shop);
        var stock = one(db, """
            SELECT quantity, unit_cost, supplier_id FROM IMS_PRODUCT_BATCH
            WHERE id=? AND shop_id=? AND product_id=? FOR UPDATE
            """, batch, shop, product);
        if (stock.get("supplier_id") == null) throw new Problem(409, "This batch has no supplier.");
        var quantity = Inventory.productQuantity(db, product, field(data, "quantity"));
        if (quantity.signum() <= 0 || quantity.compareTo(number(stock, "quantity")) > 0) {
            throw new Problem(409, "Enter a positive quantity within the available batch stock.");
        }

        Inventory.remove(db, shop, product, quantity);
        update(db, "UPDATE IMS_PRODUCT_BATCH SET quantity=quantity-? WHERE id=?", quantity, batch);
        update(db, """
            INSERT INTO IMS_SUPPLIER_RETURN(batch_id,supplier_id,quantity,unit_cost,reason,actor_id,request_id)
            VALUES(?,?,?,?,?,?,?)
            """, batch, stock.get("supplier_id"), quantity, stock.get("unit_cost"), reason, user.id(),request);
        return Map.of("message", "Supplier return recorded.");
    }
}
