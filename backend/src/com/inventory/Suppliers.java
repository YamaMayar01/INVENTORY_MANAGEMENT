
package com.inventory;

import java.sql.*;
import java.util.Map;
import java.util.LinkedHashMap;

import static com.inventory.Server.*;

class Suppliers {

    // Main method
    static Object run(Connection db, User user,
                      String action, Map<String, String> data)
                      throws SQLException {

        staff(user);

        if (action.equals("list")) {
            return list(db);
        }

        if (action.equals("detail")) {
            return detail(db, data);
        }

        admin(user);

        if (action.equals("add")) {
            return save(db, data, null);
        }

        if (action.equals("edit")) {
            return save(db, data, id(data, "id"));
        }

        if (action.equals("delete")) {
            return delete(db, id(data, "id"));
        }

        return unknown();
    }


    private static Object delete(Connection db, long supplier) throws SQLException {
        int deleted;
        try {
            deleted = update(db, "DELETE FROM IMS_SUPPLIER WHERE id=?", supplier);
        } catch (SQLException error) {
            if (error.getErrorCode() == 2292) {
                throw new Problem(409, "This supplier is linked to inventory or order records and cannot be deleted.");
            }
            throw error;
        }
        if (deleted == 0) throw new Problem(404, "Supplier not found.");
        return ok();
    }

    // Show all suppliers
    static Object list(Connection db)
                       throws SQLException {

        String sql = """
            SELECT s.id,
                   s.name,
                   s.phone,
                   s.email,
                   s.address,

                   NVL((
                       SELECT SUM(o.total)
                       FROM IMS_ORDERS o
                       WHERE o.supplier_id = s.id
                       AND o.received_at IS NOT NULL
                   ), 0) purchases,

                   NVL((
                       SELECT SUM(l.quantity)

                       FROM IMS_ORDER_ITEMS l

                       JOIN IMS_ORDERS o
                           ON l.order_id = o.id

                       WHERE o.supplier_id = s.id
                       AND o.received_at IS NOT NULL
                   ), 0) supplied_units

            FROM IMS_SUPPLIER s

            ORDER BY supplied_units DESC
            """;

        return rows(db, sql);
    }


    // Show supplier details
    static Object detail(Connection db,
                         Map<String, String> data)
                         throws SQLException {

        long supplier = id(data, "id");

        Object products = products(db, supplier);

        Object history = purchaseHistory(db, supplier);

        Map<String, Object> result = new LinkedHashMap<>();

        result.put("products", products);

        result.put("purchase_history", history);

        return result;
    }


    // Show supplier products
    static Object products(Connection db, long supplier)
                           throws SQLException {

        String sql = """
            SELECT id, name, cost

            FROM IMS_PRODUCT

            WHERE supplier_id = ? OR EXISTS (
                SELECT 1 FROM IMS_PRODUCT_BATCH b WHERE b.product_id=IMS_PRODUCT.id AND b.supplier_id=?
            )
            """;

        return rows(db, sql, supplier, supplier);
    }


    // Show purchase history
    static Object purchaseHistory(Connection db,
                                  long supplier)
                                  throws SQLException {

        String sql = """
            SELECT o.id,
                   h.name shop,
                   p.name product,
                   l.quantity,
                   l.unit_price,
                   o.created_at,
                   o.received_at

            FROM IMS_ORDERS o

            JOIN IMS_ORDER_ITEMS l
                ON l.order_id = o.id

            JOIN IMS_PRODUCT p
                ON p.id = l.product_id

            JOIN IMS_SHOP h
                ON h.id = o.shop_id

            WHERE o.supplier_id = ?

            ORDER BY o.id DESC
            """;

        return rows(db, sql, supplier);
    }


    private static Object save(Connection db, Map<String, String> data, Long supplier) throws SQLException {
        String name = field(data, "name").strip();
        String phone = Integrity.optionalContact(data, "phone");
        String email = Integrity.optionalContact(data, "email");
        String address = data.getOrDefault("address", "").strip();

        if (name.isEmpty() || name.length() > 120) {
            throw new Problem(400, "Enter a supplier name of 1 to 120 characters.");
        }
        if (address.length() > 300) {
            throw new Problem(400, "Supplier address must be 300 characters or fewer.");
        }

        if (supplier == null) {
            update(db, "INSERT INTO IMS_SUPPLIER (name, phone, email, address) VALUES (?, ?, ?, ?)",
                name, phone, email, address);
        } else {
            int changed = update(db, "UPDATE IMS_SUPPLIER SET name=?, phone=?, email=?, address=? WHERE id=?",
                name, phone, email, address, supplier);
            if (changed == 0) throw new Problem(404, "Supplier not found.");
        }
        return ok();
    }
}
