
package com.inventory;

import java.sql.*;
import java.util.*;
import static com.inventory.Server.*;

class DailyOperations {

    static Object run(Connection db, User user,
                      String action, Map<String, String> data)
                      throws SQLException {

        staff(user);

        if (action.equals("list")) {
            return list(db, user, data);
        }

        if (action.equals("transfer")) {
            return Transfers.add(db, user, data);
        }

        return unknown();
    }


    // Show operations
    static Object list(Connection db, User user,
                       Map<String, String> data)
                       throws SQLException {

        String mask = Profit.period(data);

        Map<String, Object> result = new LinkedHashMap<>();

        result.put("sales", sales(db, mask));

        result.put("received_purchases", purchases(db, mask));

        result.put("stock_movements", movements(db, mask));

        result.put("payments", payments(db, mask));
        if ("1".equals(data.get("overview"))) {
            result.put("sales_history", rows(db, """
                SELECT TO_CHAR(days.sale_day, 'YYYY-MM-DD') sale_day,
                       NVL(SUM(o.total), 0) revenue
                FROM (SELECT TRUNC(SYSDATE) - 7 + LEVEL sale_day FROM dual CONNECT BY LEVEL <= 7) days
                LEFT JOIN IMS_ORDERS o ON o.kind = 'SALE' AND o.cancelled_at IS NULL
                    AND o.received_at >= days.sale_day AND o.received_at < days.sale_day + 1
                GROUP BY days.sale_day ORDER BY days.sale_day
                """));
        }

        if (user.admin()) {
            result.put("activity", activity(db, mask));
        }

        return result;
    }


    // Show sales
    static Object sales(Connection db, String mask)
                        throws SQLException {

        String sql = "SELECT o.id, CASE WHEN o.pooled_sale=1 THEN 'Shop fulfillment' ELSE h.name END shop, "
                   + "a.name recorded_by, o.payment, "
                   + "SUM(l.quantity) units, "
                   + "o.total, o.paid, o.created_at "
                   + "FROM IMS_ORDERS o "
                   + "JOIN IMS_ORDER_ITEMS l ON l.order_id = o.id "
                   + "JOIN IMS_SHOP h ON h.id = o.shop_id "
                   + "JOIN IMS_ACCOUNT a ON a.id = o.actor_id "
                   + "WHERE o.kind = 'SALE' "
                   + "AND TRUNC(o.received_at, ?) = TRUNC(SYSDATE, ?) "
                   + "GROUP BY o.id, h.name, o.pooled_sale, a.name, o.payment, "
                   + "o.total, o.paid, o.created_at "
                   + "ORDER BY o.id DESC";

        return rows(db, sql, mask, mask);
    }


    // Show received purchases
    static Object purchases(Connection db, String mask)
                            throws SQLException {

        String sql = "SELECT o.id, v.name supplier, "
                   + "h.name shop, p.name product, "
                   + "l.quantity, l.unit_price, COALESCE(l.fifo_total,ROUND(l.quantity*l.unit_price,2)) subtotal, o.received_at "
                   + "FROM IMS_ORDERS o "
                   + "JOIN IMS_SUPPLIER v ON v.id = o.supplier_id "
                   + "JOIN IMS_SHOP h ON h.id = o.shop_id "
                   + "JOIN IMS_ORDER_ITEMS l ON l.order_id = o.id "
                   + "JOIN IMS_PRODUCT p ON p.id = l.product_id "
                   + "WHERE o.kind = 'PURCHASE' "
                   + "AND TRUNC(o.received_at, ?) = TRUNC(SYSDATE, ?) "
                   + "ORDER BY o.id DESC";

        return rows(db, sql, mask, mask);
    }


    // Show stock movements
    static Object movements(Connection db, String mask)
                            throws SQLException {

        String sql = "SELECT m.kind, p.name product, "
                   + "h.name source_shop, m.shop_id source_id, "
                   + "t.name destination, "
                   + "m.target_shop destination_id, "
                   + "m.quantity, m.reason, m.loss, m.created_at, "
                   + "CASE WHEN m.kind = 'TRANSFER' "
                   + "AND m.shop_id = m.target_shop "
                   + "THEN 'Invalid same-location transfer' "
                   + "END validation_status "
                   + "FROM IMS_MOVEMENT m "
                   + "JOIN IMS_PRODUCT p ON p.id = m.product_id "
                   + "JOIN IMS_SHOP h ON h.id = m.shop_id "
                   + "LEFT JOIN IMS_SHOP t ON t.id = m.target_shop "
                   + "WHERE TRUNC(m.created_at, ?) = TRUNC(SYSDATE, ?) "
                   + "ORDER BY m.id DESC";

        return rows(db, sql, mask, mask);
    }


    // Show payments
    static Object payments(Connection db, String mask)
                           throws SQLException {

        String sql = "SELECT p.order_id, o.kind, p.amount, p.created_at "
                   + "FROM IMS_PAYMENT p JOIN IMS_ORDERS o ON o.id=p.order_id "
                   + "WHERE TRUNC(p.created_at, ?) = TRUNC(SYSDATE, ?) "
                   + "ORDER BY p.id DESC";

        return rows(db, sql, mask, mask);
    }


    // Show user activity
    static Object activity(Connection db, String mask)
                           throws SQLException {

        String sql = "SELECT a.name, CASE WHEN l.action IN ('STOCK_TRANSFER', 'operations/transfer') THEN 'Transfer Stock' ELSE l.action END action, l.details, l.created_at "
                   + "FROM IMS_LOG l "
                   + "JOIN IMS_ACCOUNT a ON a.id = l.actor_id "
                   + "WHERE TRUNC(l.created_at, ?) = TRUNC(SYSDATE, ?) "
                   + "ORDER BY l.id DESC";

        return rows(db, sql, mask, mask);
    }
}
