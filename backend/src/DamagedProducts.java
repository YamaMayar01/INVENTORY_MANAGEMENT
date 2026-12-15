package com.inventory;

import java.sql.*;
import java.util.Map;
import static com.inventory.Server.*;

class DamagedProducts {

    static Object run(Connection db, User user,
                      String action, Map<String, String> data)
                      throws SQLException {

        staff(user);

        if (action.equals("list")) {
            return list(db);
        }

        return unknown();
    }


    // Show damaged products
    static Object list(Connection db) throws SQLException {

        String sql = "SELECT id, product_name product, "
                   + "shop_name shop, quantity, reason, "
                   + "loss, created_at, reported_by "
                   + "FROM V_DAMAGED_PRODUCTS "
                   + "ORDER BY id DESC";

        return rows(db, sql);
    }


}
