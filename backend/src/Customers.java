package com.inventory;

import java.sql.*;
import java.util.*;
import static com.inventory.Server.*;

class Customers {

    static Object run(Connection db, User user,
                      String action, Map<String, String> data)
                      throws SQLException {

        // Customer permissions
        if (user.customer()) {

            long customerId = user.id();

            if (action.equals("list")) {

                String sql = "SELECT id, name, username, email, phone, address "
                           + "FROM IMS_ACCOUNT WHERE id = ?";

                return rows(db, sql, customerId);
            }

            if (action.equals("edit")) {

                return Accounts.edit(db, customerId, data);
            }

            return unknown();
        }

        // Customer purchase history
        if (action.equals("history")) {

            long customerId = id(data, "id");

            String sql = "SELECT o.id, h.name shop, o.created_at, "
                       + "o.total, o.paid, o.total-o.paid balance, o.payment "
                       + "FROM IMS_ORDERS o "
                       + "JOIN IMS_SHOP h ON h.id = o.shop_id "
                       + "WHERE o.kind = 'SALE' AND o.received_at IS NOT NULL AND o.customer_id = ? "
                       + "ORDER BY o.id DESC";

            Object history = rows(db, sql, customerId);

            return Map.of("purchase_history", history);
        }

        // Manage customers
        String role = "CUSTOMER";

        return Accounts.manage(db, user, role, action, data);
    }
}