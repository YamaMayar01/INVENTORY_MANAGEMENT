package com.inventory;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.inventory.Server.*;

class Shops {

    // Main method
    static Object run(Connection db, User user,
                      String action, Map<String, String> data)
                      throws SQLException {

        admin(user);

        return switch (action) {
            case "list" -> list(db);
            case "detail" -> detail(db, data);
            case "delete" -> delete(db, data);
            case "warehouse" -> warehouse(db, data);
            case "rename" -> rename(db, data);
            case "add" -> add(db, data);
            default -> unknown();
        };
    }


    // Show financial totals and quantities separately for each base unit.
    // IMS_ORDERS.total is already net of discounts. return_amount reverses the
    // sale value; refund_amount is shown as cash returned to the customer but
    // is not deducted again from profit, or the same return would be counted twice.
    static Object list(Connection db) throws SQLException {

        String sql = """
            WITH completed_sales AS (
                SELECT o.id,
                       o.shop_id,
                       o.total,
                       o.discount
                FROM IMS_ORDERS o
                WHERE o.kind = 'SALE'
                  AND o.received_at IS NOT NULL
                  AND o.cancelled_at IS NULL
            ),
            sales_totals AS (
                SELECT shop_id,
                       SUM(total + discount) sales_before_discount,
                       SUM(discount) discounts,
                       SUM(total) sales_after_discount
                FROM completed_sales
                GROUP BY shop_id
            ),
            return_totals AS (
                SELECT s.shop_id,
                       SUM(r.return_amount) sales_returns,
                       SUM(r.refund_amount) refunds_paid
                FROM IMS_SALE_RETURN r
                JOIN completed_sales s ON s.id = r.order_id
                GROUP BY s.shop_id
            ),
            unit_activity AS (
                SELECT s.shop_id,
                       p.unit,
                       SUM(i.quantity) sold_quantity,
                       0 returned_quantity
                FROM completed_sales s
                JOIN IMS_ORDER_ITEMS i ON i.order_id = s.id
                JOIN IMS_PRODUCT p ON p.id = i.product_id
                GROUP BY s.shop_id, p.unit

                UNION ALL

                SELECT s.shop_id,
                       p.unit,
                       0 sold_quantity,
                       SUM(r.quantity) returned_quantity
                FROM IMS_SALE_RETURN r
                JOIN completed_sales s ON s.id = r.order_id
                JOIN IMS_PRODUCT p ON p.id = r.product_id
                GROUP BY s.shop_id, p.unit
            ),
            unit_totals AS (
                SELECT shop_id,
                       SUM(CASE WHEN unit = 'pcs'
                                THEN sold_quantity - returned_quantity ELSE 0 END) units_sold_pcs,
                       SUM(CASE WHEN unit = 'kg'
                                THEN sold_quantity - returned_quantity ELSE 0 END) units_sold_kg,
                       SUM(CASE WHEN unit = 'L'
                                THEN sold_quantity - returned_quantity ELSE 0 END) units_sold_l
                FROM unit_activity
                GROUP BY shop_id
            ),
            cost_totals AS (
                SELECT s.shop_id,
                       SUM(COALESCE(
                           (
                               SELECT SUM(b.quantity * b.unit_cost)
                               FROM IMS_SALES_BATCH b
                               WHERE b.order_id = i.order_id
                                 AND b.product_id = i.product_id
                           ),
                           i.quantity * i.unit_cost
                       )) cost_of_sold_items
                FROM completed_sales s
                JOIN IMS_ORDER_ITEMS i ON i.order_id = s.id
                GROUP BY s.shop_id
            ),
            damage_totals AS (
                SELECT m.shop_id,
                       SUM(m.loss) damage
                FROM IMS_MOVEMENT m
                WHERE m.kind = 'DAMAGE'
                  AND NOT EXISTS (
                      SELECT 1
                      FROM IMS_SALE_RETURN r
                      WHERE r.loss_id = m.id
                  )
                GROUP BY m.shop_id
            ),
            expense_totals AS (
                SELECT shop_id, SUM(amount) operating_expenses
                FROM IMS_EXPENSE
                GROUP BY shop_id
            ),
            purchase_totals AS (
                SELECT shop_id, SUM(total) purchases
                FROM IMS_ORDERS
                WHERE kind = 'PURCHASE'
                  AND received_at IS NOT NULL
                  AND cancelled_at IS NULL
                GROUP BY shop_id
            )
            SELECT h.id,
                   h.name,
                   h.address,
                   CASE WHEN h.warehouse = 1 THEN 'Warehouse' ELSE 'Shop' END location_type,
                   NVL(st.sales_before_discount, 0) sales_before_discount,
                   NVL(st.discounts, 0) discounts,
                   NVL(st.sales_after_discount, 0) sales_after_discount,
                   NVL(rt.sales_returns, 0) sales_returns,
                   NVL(rt.refunds_paid, 0) refunds_paid,
                   NVL(st.sales_after_discount, 0) - NVL(rt.sales_returns, 0) revenue,
                   NVL(ut.units_sold_pcs, 0) units_sold_pcs,
                   NVL(ut.units_sold_kg, 0) units_sold_kg,
                   NVL(ut.units_sold_l, 0) units_sold_l,
                   NVL(ct.cost_of_sold_items, 0) cost_of_sold_items,
                   NVL(dt.damage, 0) damage,
                   NVL(et.operating_expenses, 0) operating_expenses,
                   NVL(st.sales_after_discount, 0)
                     - NVL(rt.sales_returns, 0)
                     - NVL(ct.cost_of_sold_items, 0)
                     - NVL(dt.damage, 0)
                     - NVL(et.operating_expenses, 0) net,
                   NVL(pt.purchases, 0) purchases
            FROM IMS_SHOP h
            LEFT JOIN sales_totals st ON st.shop_id = h.id
            LEFT JOIN return_totals rt ON rt.shop_id = h.id
            LEFT JOIN unit_totals ut ON ut.shop_id = h.id
            LEFT JOIN cost_totals ct ON ct.shop_id = h.id
            LEFT JOIN damage_totals dt ON dt.shop_id = h.id
            LEFT JOIN expense_totals et ON et.shop_id = h.id
            LEFT JOIN purchase_totals pt ON pt.shop_id = h.id
            WHERE h.active = 1
            ORDER BY net DESC, h.name
            """;

        return rows(db, sql);
    }


    // Show detailed sales, purchases, transfers, and stock settings.
    static Object detail(Connection db,
                         Map<String, String> data) throws SQLException {

        long shop = id(data, "id");
        Map<String, Object> result = new LinkedHashMap<>();

        result.put("sales", sales(db, shop));
        result.put("top_five", topFive(db, shop));
        result.put("purchases", purchases(db, shop));
        result.put("transfers", transfers(db, shop));
        result.put("stock_settings", rows(db, """
            SELECT p.name product,
                   p.unit,
                   s.quantity stock,
                   COALESCE(s.stock_alarm, p.alarm) low_stock_limit,
                   s.max_quantity maximum_stock
            FROM IMS_STOCK s
            JOIN IMS_PRODUCT p ON p.id = s.product_id
            WHERE s.shop_id = ?
              AND p.active = 1
            ORDER BY p.name, p.id
            """, shop));

        return result;
    }


    // Show sales by product and preserve the product's base unit.
    static Object sales(Connection db, long shop) throws SQLException {

        String sql = """
            WITH sold AS (
                SELECT p.id product_id,
                       p.name,
                       p.unit,
                       o.shop_id,
                       SUM(i.quantity) sold_units,
                       SUM(i.quantity * i.unit_price) gross
                FROM IMS_ORDERS o
                JOIN IMS_ORDER_ITEMS i ON i.order_id = o.id
                JOIN IMS_PRODUCT p ON p.id = i.product_id
                WHERE o.kind = 'SALE'
                  AND o.received_at IS NOT NULL
                  AND o.cancelled_at IS NULL
                  AND o.shop_id = ?
                GROUP BY p.id, p.name, p.unit, o.shop_id
            ),
            returned AS (
                SELECT o.shop_id,
                       r.product_id,
                       SUM(r.quantity) returned_units
                FROM IMS_SALE_RETURN r
                JOIN IMS_ORDERS o ON o.id = r.order_id
                WHERE o.kind = 'SALE'
                  AND o.received_at IS NOT NULL
                  AND o.cancelled_at IS NULL
                  AND o.shop_id = ?
                GROUP BY o.shop_id, r.product_id
            )
            SELECT s.name,
                   s.unit,
                   s.sold_units,
                   NVL(r.returned_units, 0) returned_units,
                   s.sold_units - NVL(r.returned_units, 0) net_units,
                   s.gross
            FROM sold s
            LEFT JOIN returned r
              ON r.shop_id = s.shop_id
             AND r.product_id = s.product_id
            ORDER BY net_units DESC, s.name
            """;

        return rows(db, sql, shop, shop);
    }


    // Rank the top five products separately for pcs, kg and L.
    // Comparing quantities from unlike units in one ranking is misleading.
    static Object topFive(Connection db, long shop) throws SQLException {

        String sql = """
            WITH sold AS (
                SELECT p.id product_id,
                       p.name,
                       p.unit,
                       o.shop_id,
                       SUM(i.quantity) sold_units
                FROM IMS_ORDERS o
                JOIN IMS_ORDER_ITEMS i ON i.order_id = o.id
                JOIN IMS_PRODUCT p ON p.id = i.product_id
                WHERE o.kind = 'SALE'
                  AND o.received_at IS NOT NULL
                  AND o.cancelled_at IS NULL
                  AND o.shop_id = ?
                GROUP BY p.id, p.name, p.unit, o.shop_id
            ),
            returned AS (
                SELECT o.shop_id,
                       r.product_id,
                       SUM(r.quantity) returned_units
                FROM IMS_SALE_RETURN r
                JOIN IMS_ORDERS o ON o.id = r.order_id
                WHERE o.kind = 'SALE'
                  AND o.received_at IS NOT NULL
                  AND o.cancelled_at IS NULL
                  AND o.shop_id = ?
                GROUP BY o.shop_id, r.product_id
            ),
            ranked AS (
                SELECT s.name,
                       s.unit,
                       s.sold_units - NVL(r.returned_units, 0) units,
                       ROW_NUMBER() OVER (
                           PARTITION BY s.unit
                           ORDER BY s.sold_units - NVL(r.returned_units, 0) DESC,
                                    s.name
                       ) unit_rank
                FROM sold s
                LEFT JOIN returned r
                  ON r.shop_id = s.shop_id
                 AND r.product_id = s.product_id
            )
            SELECT name, unit, units
            FROM ranked
            WHERE unit_rank <= 5
            ORDER BY unit, unit_rank
            """;

        return rows(db, sql, shop, shop);
    }

    // Show completed purchases only; pending and cancelled orders are excluded.
    static Object purchases(Connection db, long shop) throws SQLException {

        String sql = """
            SELECT o.id,
                   p.name,
                   p.unit,
                   i.quantity,
                   i.unit_price,
                   o.received_at
            FROM IMS_ORDERS o
            JOIN IMS_ORDER_ITEMS i ON i.order_id = o.id
            JOIN IMS_PRODUCT p ON p.id = i.product_id
            WHERE o.kind = 'PURCHASE'
              AND o.shop_id = ?
              AND o.received_at IS NOT NULL
              AND o.cancelled_at IS NULL
            ORDER BY o.id DESC, p.name
            """;

        return rows(db, sql, shop);
    }


    // Show incoming and outgoing transfers, including their current status.
    static Object transfers(Connection db, long shop) throws SQLException {

        String sql = """
            SELECT t.id transfer_id,
                   p.name product,
                   p.unit,
                   d.quantity,
                   t.from_shop_id source_shop_id,
                   src.name source_shop,
                   t.to_shop_id target_shop_id,
                   dst.name target_shop,
                   CASE WHEN t.from_shop_id = ? THEN 'OUTGOING' ELSE 'INCOMING' END direction,
                   t.status,
                   t.reason,
                   t.notes,
                   t.created_at,
                   t.completed_at
            FROM IMS_TRANSFER t
            JOIN IMS_TRANSFER_DETAIL d ON d.transfer_id = t.id
            JOIN IMS_PRODUCT p ON p.id = d.product_id
            JOIN IMS_SHOP src ON src.id = t.from_shop_id
            JOIN IMS_SHOP dst ON dst.id = t.to_shop_id
            WHERE t.from_shop_id = ?
               OR t.to_shop_id = ?
            ORDER BY t.id DESC, p.name
            """;

        return rows(db, sql, shop, shop, shop);
    }


    // Deactivate a location only when no stock or unresolved transaction remains.
    static Object delete(Connection db,
                         Map<String, String> data) throws SQLException {

        long shop = id(data, "id");

        one(db, """
            SELECT id
            FROM IMS_SHOP
            WHERE id = ?
              AND active = 1
            FOR UPDATE
            """, shop);

        requireNoRelatedRows(db, """
            SELECT product_id
            FROM IMS_STOCK
            WHERE shop_id = ?
              AND quantity > 0
            """, "Transfer or reconcile the remaining stock before deactivating this location.", shop);

        requireNoRelatedRows(db, """
            SELECT id
            FROM IMS_PRODUCT_BATCH
            WHERE shop_id = ?
              AND quantity > 0
            """, "This location still has product batches with remaining quantity.", shop);

        // A cancelled purchase is not an open transaction and must not block deletion.
        requireNoRelatedRows(db, """
            SELECT id
            FROM IMS_ORDERS
            WHERE shop_id = ?
              AND kind = 'PURCHASE'
              AND received_at IS NULL
              AND cancelled_at IS NULL
            """, "Resolve or cancel pending purchase orders before deactivating this location.", shop);

        requireNoRelatedRows(db, """
            SELECT id
            FROM IMS_ORDERS
            WHERE shop_id = ?
              AND kind = 'SALE'
              AND received_at IS NULL
              AND cancelled_at IS NULL
            """, "Resolve or cancel pending sales orders before deactivating this location.", shop);

        requireNoRelatedRows(db, """
            SELECT id
            FROM IMS_TRANSFER
            WHERE status = 'PENDING'
              AND (from_shop_id = ? OR to_shop_id = ?)
            """, "Complete or cancel incoming and outgoing transfers before deactivating this location.", shop, shop);

        int changed = update(db, """
            UPDATE IMS_SHOP
            SET active = 0,
                warehouse = 0
            WHERE id = ?
              AND active = 1
            """, shop);

        if (changed != 1) {
            throw new Problem(404, "Location unavailable.");
        }

        return Map.of("message", "Location removed from active shops.");
    }


    // Convert a shop into the only central warehouse.
    static Object warehouse(Connection db,
                            Map<String, String> data) throws SQLException {

        long shop = id(data, "id");
        requireSingleWarehouse(db, shop);

        int changed = update(db, """
            UPDATE IMS_SHOP
            SET warehouse = 1
            WHERE id = ?
              AND active = 1
            """, shop);

        if (changed != 1) {
            throw new Problem(404, "Location unavailable.");
        }

        return ok();
    }


    // Rename an active shop or warehouse.
    static Object rename(Connection db,
                         Map<String, String> data) throws SQLException {

        long shop = id(data, "id");
        String name = field(data, "name");
        requireUniqueName(db, name, shop);

        int changed = update(db, """
            UPDATE IMS_SHOP
            SET name = ?
            WHERE id = ?
              AND active = 1
            """, name, shop);

        if (changed != 1) {
            throw new Problem(404, "Location unavailable.");
        }

        return ok();
    }


    // Add a new shop or warehouse.
    static Object add(Connection db,
                      Map<String, String> data) throws SQLException {

        String name = field(data, "name");
        String address = data.get("address");
        int warehouse = "1".equals(data.get("warehouse")) ? 1 : 0;

        requireUniqueName(db, name, 0);
        if (warehouse == 1) {
            requireSingleWarehouse(db, 0);
        }

        update(db, """
            INSERT INTO IMS_SHOP (name, address, warehouse)
            VALUES (?, ?, ?)
            """, name, address, warehouse);

        return ok();
    }


    // Serialize warehouse and name changes, then provide a clear validation error.
    private static void lockShopTable(Connection db) throws SQLException {
        try (Statement statement = db.createStatement()) {
            statement.execute("LOCK TABLE IMS_SHOP IN EXCLUSIVE MODE");
        }
    }

    private static void requireSingleWarehouse(Connection db,
                                               long currentShop) throws SQLException {

        lockShopTable(db);

        if (currentShop > 0 && rows(db, """
            SELECT id
            FROM IMS_SHOP
            WHERE id = ?
              AND active = 1
            """, currentShop).isEmpty()) {
            throw new Problem(404, "Location unavailable.");
        }

        if (!rows(db, """
            SELECT id
            FROM IMS_SHOP
            WHERE warehouse = 1
              AND active = 1
              AND id <> ?
            """, currentShop).isEmpty()) {
            throw new Problem(409,
                "A central warehouse already exists. Only one warehouse is allowed.");
        }
    }


    // Match the database-wide unique name index, including inactive rows.
    static void requireUniqueName(Connection db,
                                  String name,
                                  long currentId) throws SQLException {

        lockShopTable(db);

        if (!rows(db, """
            SELECT id
            FROM IMS_SHOP
            WHERE id <> ?
              AND LOWER(TRIM(name)) = LOWER(TRIM(?))
            """, currentId, name).isEmpty()) {
            throw new Problem(409,
                "This name is already used by a shop or warehouse. Choose a different name.");
        }
    }


    private static void requireNoRelatedRows(Connection db,
                                             String sql,
                                             String message,
                                             Object... parameters) throws SQLException {

        if (!rows(db, sql, parameters).isEmpty()) {
            throw new Problem(409, message);
        }
    }
}
