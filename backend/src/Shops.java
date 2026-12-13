package com.inventory;

import java.sql.*;
import java.util.Map;

import static com.inventory.Server.*;

class Shops {

    // Add new shop or warehouse
    static Object add(Connection db,
                      Map<String, String> data)
                      throws SQLException {

        String name = field(data, "name");

        String address = data.get("address");

        int warehouse = 0;

        if ("1".equals(data.get("warehouse"))) {
            warehouse = 1;
        }

        requireUniqueName(db, name, 0);

        String sql = """
            INSERT INTO IMS_SHOP
            (name, address, warehouse)
            VALUES (?, ?, ?)
            """;

        update(db, sql, name, address, warehouse);

        return ok();
    }


    // Check duplicate shop name
    static void requireUniqueName(Connection db,
                                  String name,
                                  long currentId)
                                  throws SQLException {

        // Lock table
        try (Statement statement = db.createStatement()) {

            statement.execute(
                "LOCK TABLE IMS_SHOP IN EXCLUSIVE MODE"
            );
        }


        // Find duplicate name
        String sql = """
            SELECT id
            FROM IMS_SHOP

            WHERE id <> ?
            AND active = 1
            AND LOWER(TRIM(name)) = LOWER(TRIM(?))
            """;

        if (!rows(db, sql, currentId, name).isEmpty()) {

            throw new Problem(409,
                "This name is already used by a shop or warehouse. Choose a different name.");
        }
    }
    // Show all shops and warehouses
static Object list(Connection db)
                   throws SQLException {

    String sql = """
             SELECT h.id,
               h.name,
               h.address,

               CASE
                   WHEN h.warehouse = 1 THEN 'Warehouse'
                   ELSE 'Shop'
               END location_type,

               NVL((
                   SELECT SUM(total)
                   FROM IMS_ORDERS
                   WHERE kind = 'SALE' AND received_at IS NOT NULL
                   AND shop_id = h.id
               ), 0) revenue,

               NVL((
                   SELECT SUM(l.quantity)
                   FROM IMS_ORDER_ITEMS l
                   JOIN IMS_ORDERS o
                       ON o.id = l.order_id
                   WHERE o.shop_id = h.id
                   AND o.kind = 'SALE' AND o.received_at IS NOT NULL
               ), 0) units_sold,

               NVL((
                   SELECT SUM(total)
                   FROM IMS_ORDERS
                   WHERE kind = 'SALE' AND received_at IS NOT NULL
                   AND shop_id = h.id
               ), 0)

               -

               NVL((
                   SELECT SUM(COALESCE((SELECT SUM(b.quantity*b.unit_cost) FROM IMS_SALES_BATCH b WHERE b.order_id=l.order_id AND b.product_id=l.product_id),l.quantity*l.unit_cost))
                   FROM IMS_ORDER_ITEMS l
                   JOIN IMS_ORDERS o
                       ON o.id = l.order_id
                   WHERE o.shop_id = h.id
                   AND o.kind = 'SALE' AND o.received_at IS NOT NULL
               ), 0)

               -

               NVL((
                   SELECT SUM(loss)
                   FROM IMS_MOVEMENT
                   WHERE shop_id = h.id
               ), 0) - NVL((SELECT SUM(amount) FROM IMS_EXPENSE WHERE shop_id=h.id),0) net,

               NVL((
                   SELECT SUM(total)
                   FROM IMS_ORDERS
                   WHERE kind = 'PURCHASE'
                   AND shop_id = h.id
                   AND received_at IS NOT NULL
               ), 0) purchases

        FROM IMS_SHOP h

        WHERE h.active = 1

        ORDER BY net DESC
        """;

    return rows(db, sql);
}
}