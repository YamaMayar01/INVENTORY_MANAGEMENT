package com.inventory;

import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;

import static com.inventory.Server.*;

final class SaleReturns {
    static Object run(Connection db, User user, String action, Map<String, String> data) throws SQLException {
        staff(user);
        return switch (action) {
            case "list" -> list(db, 0);
            case "add" -> add(db, user, data);
            case "send" -> sendToSupplier(db, user, id(data, "id"));
            default -> unknown();
        };
    }

    static Object list(Connection db, long order) throws SQLException {
        return rows(db, """
            SELECT r.id,r.order_id,c.name customer,p.name product,r.batch_id,r.quantity,p.unit,
                   r.reason,s.name supplier,CASE WHEN r.restocked=1 THEN 'RESTOCKED' ELSE r.status END status,m.loss,r.created_at,r.sent_at
            FROM IMS_SALE_RETURN r
            JOIN IMS_ORDERS o ON o.id=r.order_id
            LEFT JOIN IMS_ACCOUNT c ON c.id=o.customer_id
            JOIN IMS_PRODUCT p ON p.id=r.product_id
            LEFT JOIN IMS_SUPPLIER s ON s.id=r.supplier_id
            LEFT JOIN IMS_MOVEMENT m ON m.id=r.loss_id
            WHERE (? = 0 OR r.order_id = ?)
            ORDER BY r.id DESC
            """, order, order);
    }

    private static Object add(Connection db, User user, Map<String, String> data) throws SQLException {
        String request=Integrity.requestId(data);
        if (Integrity.alreadyRecorded(db,Integrity.Entry.CUSTOMER_RETURN,user.id(),request)) return ok();
        long order = id(data, "order_id");
        long product = id(data, "product_id");
        long batch = id(data, "batch_id");
        var sale = one(db, """
            SELECT shop_id,received_at,cancelled_at
            FROM IMS_ORDERS WHERE id=? AND kind='SALE' FOR UPDATE
            """, order);
        if (sale.get("received_at") == null || sale.get("cancelled_at") != null)
            throw new Problem(409, "Only completed sales can be returned.");

        var allocation = one(db, """
            SELECT a.quantity,a.unit_cost,b.supplier_id,b.shop_id,p.unit,b.expiry_date
            FROM IMS_SALES_BATCH a
            JOIN IMS_PRODUCT_BATCH b ON b.id=a.batch_id
            JOIN IMS_PRODUCT p ON p.id=a.product_id
            WHERE a.order_id=? AND a.product_id=? AND a.batch_id=?
            """, order, product, batch);
        var quantity = Inventory.productQuantity((String) allocation.get("unit"), field(data, "quantity"));
        var returned = number(one(db, """
            SELECT NVL(SUM(quantity),0) quantity FROM IMS_SALE_RETURN
            WHERE order_id=? AND product_id=? AND batch_id=?
            """, order, product, batch), "quantity");
        if (returned.add(quantity).compareTo(number(allocation, "quantity")) > 0)
            throw new Problem(409, "Return quantity exceeds the unreturned quantity for this batch.");

        String reason = field(data, "reason");
        if (reason.length() > 400) throw new Problem(400, "Use up to 400 characters for the return reason.");
        String decision=field(data,"decision");
        boolean restock="RESTOCK".equals(decision);
        String status = switch (decision) {
            case "WARRANTY" -> "SUPPLIER_PENDING";
            case "EXPIRED" -> "LOSS";
            case "OTHER", "RESTOCK" -> "ON_HOLD";
            default -> throw new Problem(400, "Choose how to handle the return.");
        };
        Object supplier = allocation.get("supplier_id");
        if (status.equals("SUPPLIER_PENDING") && supplier == null)
            throw new Problem(409, "The original batch has no recorded supplier.");

        if (restock) {
            long shop=number(allocation,"shop_id").longValueExact();
            Inventory.lock(db,product);
            Inventory.lockActiveShop(db,shop);
            try {
                Inventory.checkCapacity(db,shop,product,quantity,null,"restocked");
            } catch (Problem error) {
                if (error.status!=409) throw error;
                throw new Problem(409,error.getMessage()+" Record the return as On Hold while arranging capacity.");
            }
            int restored=update(db,"""
                UPDATE IMS_PRODUCT_BATCH SET quantity=quantity+?
                WHERE id=? AND quantity+?<=received_quantity
                  AND (expiry_date IS NULL OR expiry_date>=TRUNC(SYSDATE))
                """,quantity,batch,quantity);
            if (restored!=1) throw new Problem(409,"This return cannot be restored to its original batch.");
            Inventory.add(db,shop,product,quantity);
        }

        Long lossId = null;
        if (status.equals("LOSS")) {
            var loss = number(allocation, "unit_cost").multiply(quantity).setScale(2, RoundingMode.HALF_UP);
            lossId = insert(db, """
                INSERT INTO IMS_MOVEMENT (kind,product_id,shop_id,quantity,actor_id,reason,loss)
                VALUES ('DAMAGE',?,?,?,?,?,?)
                """, product, allocation.get("shop_id"), quantity, user.id(),
                "Customer return from sale #" + order + " (warranty expired)", loss);
        }

        long result = insert(db, """
            INSERT INTO IMS_SALE_RETURN
                (order_id,product_id,batch_id,supplier_id,quantity,reason,status,actor_id,loss_id,restocked,request_id)
            VALUES (?,?,?,?,?,?,?,?,?,?,?)
            """, order, product, batch, supplier, quantity, reason, status, user.id(), lossId, restock ? 1 : 0,request);
        return Map.of("id", result);
    }

    private static Object sendToSupplier(Connection db, User user, long id) throws SQLException {
        int changed = update(db, """
            UPDATE IMS_SALE_RETURN SET status='SUPPLIER_SENT',sent_at=SYSDATE,sent_by=?
            WHERE id=? AND status='SUPPLIER_PENDING'
            """, user.id(), id);
        if (changed != 1) throw new Problem(409, "Only returns awaiting the supplier can be marked sent.");
        return ok();
    }
}
