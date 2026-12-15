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
            default -> unknown();
        };
    }

    static Object list(Connection db, long order) throws SQLException {
        return rows(db, """
            SELECT r.id,r.order_id,c.name customer,p.name product,r.batch_id,r.quantity,p.unit,
                   r.reason,s.name supplier,r.status,m.loss,r.created_at,r.sent_at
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
}
