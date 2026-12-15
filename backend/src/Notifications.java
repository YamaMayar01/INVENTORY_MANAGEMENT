
package com.inventory;

import java.sql.*;
import java.util.Map;
import static com.inventory.Server.*;

class Notifications {

    static Object run(Connection db, User user,
                      String action, Map<String, String> data)
                      throws SQLException {

        if (!action.equals("list")) {
            return unknown();
        }

        // Customer notifications
        if (user.customer()) {

            Object discount = customerDiscount(db, user.id());

            return Map.of("discounts", discount);
        }

        // Stock and credit notifications
        Object stock = lowStock(db, "1".equals(data.get("overview")));

        Object credit = overdue(db);
        Object purchases = rows(db,"SELECT id,shop_id,total FROM IMS_PURCHASE_ORDER WHERE status='PENDING' ORDER BY id");
        Object transfers = rows(db,"SELECT id,from_shop_id,to_shop_id FROM IMS_TRANSFER WHERE status='PENDING' ORDER BY id");
        Object sales = rows(db,"SELECT id,customer_id,shop_id,total FROM IMS_SALES_ORDER WHERE status='PENDING' ORDER BY id");

        // Admin notifications
        if (user.admin()) {

            Object discount = allDiscounts(db);

            return Map.of(
                "low_stock", stock,
                "overdue", credit,
                "discounts", discount, "pending_purchases", purchases, "pending_transfers", transfers, "customer_orders", sales
            );
        }

        // Employee notifications
        return Map.of(
            "low_stock", stock,
            "overdue", credit, "pending_purchases", purchases, "pending_transfers", transfers, "customer_orders", sales
        );
    }


    // Customer discount
    static Object customerDiscount(Connection db, long customerId)
                                   throws SQLException {

        String sql = """
            SELECT name customer,
                   discount,
                   discount_start,
                   discount_end
            FROM IMS_ACCOUNT
            WHERE active = 1
            AND discount_active = 1
            AND discount > 0
            AND discount_start <= TRUNC(SYSDATE)
            AND discount_end >= TRUNC(SYSDATE)
            AND id = ?
            """;

        return rows(db, sql, customerId);
    }


    // All customer discounts
    static Object allDiscounts(Connection db)
                               throws SQLException {

        String sql = """
            SELECT name customer,
                   discount,
                   discount_start,
                   discount_end
            FROM IMS_ACCOUNT
            WHERE active = 1
            AND discount_active = 1
            AND discount > 0
            AND discount_start <= TRUNC(SYSDATE)
            AND discount_end >= TRUNC(SYSDATE)
            """;

        return rows(db, sql);
    }


    // Low stock notifications
    static Object lowStock(Connection db, boolean includeIds)
                           throws SQLException {

        String sql = """
            SELECT %s p.name product,
                   h.name shop,
                   s.quantity,
                   (CASE WHEN h.warehouse=1 THEN COALESCE(s.stock_alarm,p.alarm) ELSE s.stock_alarm END) alarm

            FROM IMS_STOCK s

            JOIN IMS_PRODUCT p
                ON p.id = s.product_id

            JOIN IMS_SHOP h
                ON h.id = s.shop_id

            WHERE p.active = 1
            AND h.active = 1
            AND (s.quantity=0 OR s.quantity <= (CASE WHEN h.warehouse=1 THEN COALESCE(s.stock_alarm,p.alarm) ELSE s.stock_alarm END))

            ORDER BY s.quantity
            """.formatted(includeIds ? "p.id product_id, h.id shop_id," : "");

        return rows(db, sql);
    }


    // Overdue credit notifications
    static Object overdue(Connection db)
                          throws SQLException {

        String sql = """
            SELECT o.id,
                   c.name customer,
                   o.total - o.paid balance,
                   o.due_date

            FROM IMS_ORDERS o

            JOIN IMS_ACCOUNT c
                ON c.id = o.customer_id

            WHERE o.payment = 'CREDIT'
            AND o.received_at IS NOT NULL
            AND o.paid < o.total
            AND o.due_date < TRUNC(SYSDATE)

            ORDER BY o.due_date
            """;

        return rows(db, sql);
    }
}
