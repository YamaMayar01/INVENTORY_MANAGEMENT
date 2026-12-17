
package com.inventory;

import java.sql.*;
import java.util.Map;
import java.util.LinkedHashMap;

import static com.inventory.Server.*;

class Shops {

    // Main method
    static Object run(Connection db, User user,
                      String action, Map<String, String> data)
                      throws SQLException {

        admin(user);

        if (action.equals("list")) {
            return list(db);
        }

        if (action.equals("detail")) {
            return detail(db, data);
        }

        if (action.equals("delete")) {
            return delete(db, data);
        }

        if (action.equals("warehouse")) {
            return warehouse(db, data);
        }

        if (action.equals("rename")) {
            return rename(db, data);
        }

        if (action.equals("add")) {
            return add(db, data);
        }

        return unknown();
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


    // Show shop details
    static Object detail(Connection db,
                         Map<String, String> data)
                         throws SQLException {

        long shop = id(data, "id");

        Map<String, Object> result = new LinkedHashMap<>();

        result.put("sales", sales(db, shop));

        result.put("top_five", topFive(db, shop));

        result.put("purchases", purchases(db, shop));

        result.put("transfers", transfers(db, shop));
        result.put("stock_settings", rows(db, """
            SELECT p.name product, p.unit, s.quantity stock,
                   COALESCE(s.stock_alarm,p.alarm) low_stock_limit, s.max_quantity maximum_stock
            FROM IMS_STOCK s JOIN IMS_PRODUCT p ON p.id=s.product_id
            WHERE s.shop_id=? AND p.active=1 ORDER BY p.name,p.id
            """, shop));

        return result;
    }


    // Show sold products
    static Object sales(Connection db, long shop)
                        throws SQLException {

        String sql = """
            SELECT p.name,
                   SUM(l.quantity) units,
                   SUM(l.quantity * l.unit_price) gross

            FROM IMS_ORDERS o

            JOIN IMS_ORDER_ITEMS l
                ON l.order_id = o.id

            JOIN IMS_PRODUCT p
                ON p.id = l.product_id

            WHERE o.kind = 'SALE' AND o.received_at IS NOT NULL
            AND o.shop_id = ?

            GROUP BY p.id, p.name

            ORDER BY units DESC
            """;

        return rows(db, sql, shop);
    }


    // Show five best-selling products
    static Object topFive(Connection db, long shop)
                          throws SQLException {

        String sql = """
            SELECT p.name,
                   SUM(l.quantity) units

            FROM IMS_ORDERS o

            JOIN IMS_ORDER_ITEMS l
                ON l.order_id = o.id

            JOIN IMS_PRODUCT p
                ON p.id = l.product_id

            WHERE o.kind = 'SALE' AND o.received_at IS NOT NULL
            AND o.shop_id = ?

            GROUP BY p.id, p.name

            ORDER BY units DESC, p.name

            FETCH FIRST 5 ROWS ONLY
            """;

        return rows(db, sql, shop);
    }


    // Show purchased products
    static Object purchases(Connection db, long shop)
                            throws SQLException {

        String sql = """
            SELECT o.id,
                   p.name,
                   l.quantity,
                   l.unit_price,
                   o.received_at

            FROM IMS_ORDERS o

            JOIN IMS_ORDER_ITEMS l
                ON l.order_id = o.id

            JOIN IMS_PRODUCT p
                ON p.id = l.product_id

            WHERE o.kind = 'PURCHASE'
            AND o.shop_id = ?

            ORDER BY o.id DESC
            """;

        return rows(db, sql, shop);
    }


    // Show transferred products
    static Object transfers(Connection db, long shop)
                            throws SQLException {

        String sql = """
            SELECT p.name,
                   m.quantity,
                   m.shop_id source_shop,
                   m.target_shop,
                   m.created_at

            FROM IMS_MOVEMENT m

            JOIN IMS_PRODUCT p
                ON p.id = m.product_id

            WHERE m.target_shop = ?

            ORDER BY m.id DESC
            """;

        return rows(db, sql, shop);
    }


    // Delete shop
    static Object delete(Connection db,
                         Map<String, String> data)
                         throws SQLException {

        long shop = id(data, "id");


        // Lock shop
        String lockSql = """
            SELECT id FROM IMS_SHOP
            WHERE id = ?
            AND active = 1
            FOR UPDATE
            """;

        one(db, lockSql, shop);


        // Check remaining stock
        String stockSql = """
            SELECT product_id
            FROM IMS_STOCK
            WHERE shop_id = ?
            AND quantity > 0
            """;

        if (!rows(db, stockSql, shop).isEmpty()) {

            throw new Problem(409,
                "Transfer or reconcile remaining stock before deleting this location.");
        }


        // Check open purchase orders
        String purchaseSql = """
            SELECT id
            FROM IMS_ORDERS
            WHERE shop_id = ?
            AND kind = 'PURCHASE'
            AND received_at IS NULL
            """;

        if (!rows(db, purchaseSql, shop).isEmpty()) {

            throw new Problem(409,
                "Receive open purchase orders before deleting this location.");
        }


        // Deactivate shop
        String deleteSql = """
            UPDATE IMS_SHOP
            SET active = 0,
                warehouse = 0
            WHERE id = ?
            """;

        update(db, deleteSql, shop);

        return Map.of(
            "message", "Location removed from active shops."
        );
    }


    // Convert shop to warehouse
    static Object warehouse(Connection db,
                            Map<String, String> data)
                            throws SQLException {

        long shop = id(data, "id");

        String sql = """
            UPDATE IMS_SHOP
            SET warehouse = 1
            WHERE id = ?
            AND active = 1
            """;

        int changed = update(db, sql, shop);

        if (changed == 0) {

            throw new Problem(404,
                "Location unavailable.");
        }

        return ok();
    }


    // Rename shop
    static Object rename(Connection db,
                         Map<String, String> data)
                         throws SQLException {

        long shop = id(data, "id");

        String name = field(data, "name");

        requireUniqueName(db, name, shop);

        String sql = """
            UPDATE IMS_SHOP
            SET name = ?
            WHERE id = ?
            AND active = 1
            """;

        int changed = update(db, sql, name, shop);

        if (changed == 0) {

            throw new Problem(404,
                "Location unavailable.");
        }

        return ok();
    }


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

            AND LOWER(TRIM(name)) = LOWER(TRIM(?))
            """;

        if (!rows(db, sql, currentId, name).isEmpty()) {

            throw new Problem(409,
                "This name is already used by a shop or warehouse. Choose a different name.");
        }
    }
}
