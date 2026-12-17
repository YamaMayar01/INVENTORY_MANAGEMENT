package com.inventory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static com.inventory.Server.*;

class Batches {
    record Allocation(long id, BigDecimal quantity, BigDecimal cost, Object supplier,
                      Object purchase, Object receivedAt, Object expiry) {}

    // Show batches to staff, optionally filtered by product and shop.
    static Object run(Connection db, User user, String action,
                      Map<String, String> data) throws SQLException {
        staff(user);
        if (!action.equals("list")) {
            return unknown();
        }

        long product = data.containsKey("product_id") ? id(data, "product_id") : 0;
        long shop = data.containsKey("shop_id") ? id(data, "shop_id") : 0;
        return rows(db, """
            SELECT b.id batch_id,p.name product,p.unit,s.name shop,v.name supplier,b.purchase_order_id,
                   b.received_at,b.expiry_date,b.unit_cost,b.received_quantity,b.quantity
            FROM IMS_PRODUCT_BATCH b JOIN IMS_PRODUCT p ON p.id=b.product_id
            JOIN IMS_SHOP s ON s.id=b.shop_id LEFT JOIN IMS_SUPPLIER v ON v.id=b.supplier_id
            WHERE (? = 0 OR b.product_id = ?) AND (? = 0 OR b.shop_id = ?)
            ORDER BY b.received_at,b.id
            """, product, product, shop, shop);
    }

    // Receive stock and preserve the purchase details in its batch.
    static void receive(Connection db, long shop, long product,
                        BigDecimal quantity, BigDecimal cost,
                        Object supplier, Object order, Object expiry) throws SQLException {
        synchronize(db, shop, product);
        Inventory.add(db, shop, product, quantity);
        update(db, "UPDATE IMS_PRODUCT SET cost=? WHERE id=?", cost, product);

        update(db, """
            INSERT INTO IMS_PRODUCT_BATCH(shop_id,product_id,supplier_id,purchase_order_id,
                         unit_cost,received_quantity,quantity,expiry_date)
            VALUES(?,?,?,?,?,?,?,?)
            """, shop, product, supplier, order, cost, quantity, quantity, expiry);
    }

    // Opening balances and manual stock additions have no original purchase batch.
    static void synchronize(Connection db, long shop, long product) throws SQLException {
        Inventory.lock(db, product);
        Map<String, Object> current = one(db, """
            SELECT NVL((SELECT quantity FROM IMS_STOCK WHERE shop_id=? AND product_id=?),0) stock,
                   NVL((SELECT SUM(quantity) FROM IMS_PRODUCT_BATCH WHERE shop_id=? AND product_id=?),0) batches
            FROM dual
            """, shop, product, shop, product);

        BigDecimal unallocated = number(current, "stock").subtract(number(current, "batches"));
        if (unallocated.signum() < 0) {
            throw new Problem(409, "Stock must be reconciled with its batches.");
        }
        if (unallocated.signum() == 0) {
            return;
        }

        // Record only stock that is not already represented by a batch.
        Map<String, Object> item = one(db, "SELECT supplier_id, cost FROM IMS_PRODUCT WHERE id=?", product);
        update(db, """
                INSERT INTO IMS_PRODUCT_BATCH(shop_id,product_id,supplier_id,unit_cost,received_quantity,quantity)
                VALUES(?,?,?,?,?,?)
                """, shop, product, item.get("supplier_id"), number(item, "cost"), unallocated, unallocated);
    }

    // Allocate the oldest eligible batches first. Sales exclude expired stock.
    static List<Allocation> take(Connection db, long shop, long product,
                                 BigDecimal quantity, boolean sale) throws SQLException {
        synchronize(db, shop, product);
        Inventory.remove(db, shop, product, quantity);

        String expiryFilter = sale ? " AND (expiry_date IS NULL OR expiry_date >= TRUNC(SYSDATE))" : "";
        List<Map<String, Object>> batches = rows(db, """
            SELECT id,quantity,unit_cost,supplier_id,purchase_order_id,received_at,expiry_date
            FROM IMS_PRODUCT_BATCH WHERE shop_id=? AND product_id=? AND quantity>0
            """ + expiryFilter + " ORDER BY received_at,id FOR UPDATE", shop, product);

        BigDecimal remaining = quantity;
        List<Allocation> taken = new ArrayList<>();

        for (Map<String, Object> batch : batches) {
            if (remaining.signum() == 0) {
                break;
            }
            BigDecimal units = remaining.min(number(batch, "quantity"));
            long batchId = number(batch, "id").longValueExact();

            update(db, "UPDATE IMS_PRODUCT_BATCH SET quantity=quantity-? WHERE id=?", units, batchId);
            taken.add(new Allocation(batchId, units, number(batch, "unit_cost"), batch.get("supplier_id"),
                    batch.get("purchase_order_id"), batch.get("received_at"), batch.get("expiry_date")));
            remaining = remaining.subtract(units);
        }

        if (remaining.signum() != 0) {
            throw new Problem(409, "Insufficient eligible stock in the selected shop.");
        }
        return taken;
    }

    // Calculate the total cost using each batch's original unit cost.
    static BigDecimal cost(List<Allocation> allocations) {
        BigDecimal total = BigDecimal.ZERO;
        for (Allocation allocation : allocations) {
            total = total.add(allocation.cost().multiply(allocation.quantity()));
        }
        return total;
    }
}
