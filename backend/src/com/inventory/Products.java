package com.inventory;

import java.sql.*;
import java.util.*;
import java.math.BigDecimal;
import static com.inventory.Server.*;

class Products {

    // Handle product API actions
    static Object run(Connection db, User user, String action, Map<String, String> data) throws SQLException {
        if (action.equals("options"))
            return options(db, user);
        if (action.equals("list"))
            return list(db, user, data);
        // Only staff can access the remaining actions
        staff(user);
        switch (action) {
            case "batch-stock":
                return batchStock(db);
            case "category":
                admin(user);
                return category(db, data);
            case "delete-category":
                admin(user);
                long category = id(data, "category_id");
                try {
                    if (update(db,
                        "DELETE FROM IMS_CATEGORY WHERE id = ?",
                        category) == 0) {
                        throw new Problem(404, "Category not found.");
                    }
                } catch (SQLException error) {
                    if (error.getErrorCode() == 2292)
                        throw new Problem(409, "Move the products or subcategories to another category before deleting this category.");
                    throw error;
                }
                return Map.of("message", "Category deleted.");
            case "delete":
                admin(user);
                return delete(db, data);
            case "merge":
                admin(user);
                return mergeDuplicates(db, id(data, "id"));
            case "restock":
                throw new Problem(400, "Use a stock transfer or receive a purchase order to add stock.");
            case "add":
            case "edit":
                admin(user);
                return saveProduct(db, user, data, action);
            case "correct-unit":
                admin(user);
                return correctUnit(db, data);
            default:
                return unknown();
        }
    }

    // Correct only an unused pcs product. Never reinterpret historical quantities.
    private static Object correctUnit(Connection db, Map<String, String> data) throws SQLException {
        long product = id(data, "id");
        String unit = field(data, "unit");
        if (!List.of("kg", "L").contains(unit))
            throw new Problem(400, "Choose kg or L.");

        Inventory.lock(db, product);
        if (!rows(db, """
            SELECT 1 FROM IMS_STOCK WHERE product_id = ? AND quantity <> 0
            UNION ALL
            SELECT 1 FROM IMS_PRODUCT_BATCH WHERE product_id = ?
            UNION ALL
            SELECT 1 FROM IMS_ORDER_ITEMS WHERE product_id = ?
            UNION ALL
            SELECT 1 FROM IMS_TRANSFER_DETAIL WHERE product_id = ?
            UNION ALL
            SELECT 1 FROM IMS_MOVEMENT WHERE product_id = ?
            """, product, product, product, product, product).isEmpty())
            throw new Problem(409, "Cannot change a unit after stock, batches or transactions exist.");

        int changed = update(db, """
            UPDATE IMS_PRODUCT SET unit = ?
            WHERE id = ? AND active = 1 AND unit = 'pcs'
            """, unit, product);
        if (changed != 1)
            throw new Problem(409, "Only products currently recorded in pcs can be corrected here.");
        return ok();
    }

    // Get categories, suppliers and shops
    static Object options(Connection db, User user) throws SQLException {
        String shopSql = """
            SELECT id, name, warehouse
            FROM IMS_SHOP
            WHERE active = 1
            """ + (user.customer() ? " AND warehouse = 0 " : "")
                + " ORDER BY warehouse DESC, name";
        Object categories = rows(db, """
            SELECT id, name, parent_id
            FROM IMS_CATEGORY
            ORDER BY name
            """);
        Object shops = rows(db, shopSql);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("categories", categories);
        if (!user.customer()) {
            result.put("suppliers", rows(db, """
                SELECT id, name
                FROM IMS_SUPPLIER
                ORDER BY name
                """));
        }
        result.put("shops", shops);
        return result;
    }

    // Search and list products based on user role
    static Object list(Connection db, User user, Map<String, String> data) throws SQLException {
        String query = "%" + data.getOrDefault("q", "").toLowerCase(Locale.ROOT) + "%";
        if (user.customer())
            return customerProducts(db, data, query);
        return staffProducts(db, data, query);
    }

    // Show total stock and sellable batch quantities
    static Object batchStock(Connection db) throws SQLException {
        return rows(db, """
            SELECT b.product_id, b.shop_id, h.name shop, h.warehouse, SUM(b.quantity) quantity, SUM(
                       CASE
                           WHEN b.expiry_date IS NULL OR b.expiry_date >= TRUNC(SYSDATE) THEN b.quantity ELSE 0
                       END
                   ) sellable_quantity, COALESCE(s.stock_alarm, p.alarm) alarm, s.max_quantity
            FROM IMS_PRODUCT_BATCH b
            JOIN IMS_SHOP h ON h.id = b.shop_id AND h.active = 1
            JOIN IMS_PRODUCT p ON p.id = b.product_id AND p.active = 1
            LEFT JOIN IMS_STOCK s ON s.shop_id = b.shop_id AND s.product_id = b.product_id
            GROUP BY b.product_id, b.shop_id, h.name, h.warehouse, s.stock_alarm, p.alarm, s.max_quantity
            HAVING SUM(b.quantity) > 0 OR MAX(s.product_id) IS NOT NULL
            UNION ALL
            SELECT s.product_id, s.shop_id, h.name, h.warehouse, s.quantity, s.quantity,
                   COALESCE(s.stock_alarm, p.alarm), s.max_quantity
            FROM IMS_STOCK s
            JOIN IMS_SHOP h ON h.id = s.shop_id AND h.active = 1
            JOIN IMS_PRODUCT p ON p.id = s.product_id AND p.active = 1
            WHERE NOT EXISTS (
                SELECT 1
                FROM IMS_PRODUCT_BATCH b
                WHERE b.shop_id = s.shop_id AND b.product_id = s.product_id
            )
            ORDER BY shop, product_id
            """);
    }

    // Show available products to customers
    static Object customerProducts(Connection db, Map<String, String> data, String query) throws SQLException {
        long category = data.containsKey("category_id")
            ? id(data, "category_id") : 0;
        long shop = data.containsKey("shop_id")
            ? id(data, "shop_id") : 0;
        return rows(db, """
            SELECT p.id, p.name, c.name category, p.price, p.unit, s.shop_id, h.name shop, SUM(s.quantity) quantity
            FROM IMS_PRODUCT p
            JOIN IMS_CATEGORY c ON c.id = p.category_id
            JOIN IMS_PRODUCT_BATCH s ON s.product_id = p.id
            JOIN IMS_SHOP h ON h.id = s.shop_id
            WHERE p.active = 1 AND h.active = 1 AND h.warehouse = 0 AND s.quantity > 0 AND (
                s.expiry_date IS NULL OR s.expiry_date >= TRUNC(SYSDATE)
            ) AND LOWER(p.name) LIKE ? AND (
                ? = 0 OR p.category_id IN (
                    SELECT id
                    FROM IMS_CATEGORY
                    START WITH id = ?
                    CONNECT BY NOCYCLE PRIOR id = parent_id
                )
            ) AND (? = 0 OR h.id = ?)
            GROUP BY p.id, p.name, c.name, p.price, p.unit, s.shop_id, h.name
            ORDER BY p.name, h.name
            """, query, category, category, shop, shop);
    }

    // Show product information to staff
    static Object staffProducts(Connection db, Map<String, String> data, String query) throws SQLException {
        String sql = """
            SELECT p.id, p.name, p.category_id, p.unit, c.name category, p.supplier_id, v.name supplier,
                   p.cost, p.price, p.alarm, NVL(
                       (SELECT SUM(quantity)
                        FROM IMS_STOCK s
                        WHERE s.product_id = p.id), 0
                   ) stock
            FROM IMS_PRODUCT p
            JOIN IMS_CATEGORY c ON c.id = p.category_id
            JOIN IMS_SUPPLIER v ON v.id = p.supplier_id
            WHERE p.active = 1 AND LOWER(
                p.id || ' ' ||
                p.name || ' ' ||
                c.name || ' ' ||
                v.name || ' ' ||
                p.cost || ' ' ||
                p.price || ' ' ||
                p.alarm || ' ' ||
                NVL(
                    (SELECT SUM(quantity)
                     FROM IMS_STOCK s
                     WHERE s.product_id = p.id), 0
                )
            ) LIKE ?
            """;
        // Filter by category and its subcategories
        if (data.containsKey("category_id")) {
            sql += """
                AND p.category_id IN (
                    SELECT id
                    FROM IMS_CATEGORY
                    START WITH id = ?
                    CONNECT BY NOCYCLE PRIOR id = parent_id
                )
                ORDER BY p.name
                """;
            return rows(db, sql, query, id(data, "category_id"));
        }
        return rows(db, sql + " ORDER BY p.name", query);
    }

    // Add a category or subcategory
    static Object category(Connection db, Map<String, String> data) throws SQLException {
        String name = field(data, "name").strip();
        Long parent = null;
        if (!data.getOrDefault("parent_id", "").isBlank())
            parent = id(data, "parent_id");
        if (name.isEmpty()) throw new Problem(400, "Enter a category name.");
        try (var statement = db.createStatement()) {
            statement.execute("LOCK TABLE IMS_CATEGORY IN SHARE ROW EXCLUSIVE MODE");
        }
        if (!rows(db, "SELECT id FROM IMS_CATEGORY WHERE LOWER(TRIM(name)) = LOWER(?)", name).isEmpty()) {
            throw new Problem(409, "A category with this name already exists.");
        }
        update(db, """
            INSERT INTO IMS_CATEGORY (name, parent_id)
            VALUES (?, ?)
            """, name, parent);
        return ok();
    }

    // Archive a product after checking its stock and purchases
    static Object delete(Connection db, Map<String, String> data) throws SQLException {
        long product = id(data, "id");
        Inventory.lock(db, product);
        // Product stock must be zero
        if (!rows(db, """
            SELECT quantity
            FROM IMS_STOCK
            WHERE product_id = ? AND quantity > 0
            """, product).isEmpty()) {
            throw new Problem(409, "Stock must be zero before archiving this product.");
        }
        // Product must not have an open purchase order
        if (hasOpenPurchase(db, product))
            throw new Problem(409, "An open purchase order contains this product.");
        // Soft delete
        update(db, """
            UPDATE IMS_PRODUCT
            SET active = 0
            WHERE id = ?
            """, product);
        return ok();
    }

    // Check whether a product has an open purchase order
    static boolean hasOpenPurchase(Connection db, long product) throws SQLException {
        return !rows(db, """
            SELECT l.product_id
            FROM IMS_ORDER_ITEMS l
            JOIN IMS_ORDERS o ON o.id = l.order_id
            WHERE l.product_id = ? AND o.kind = 'PURCHASE' AND o.received_at IS NULL
            AND o.cancelled_at IS NULL
            """, product).isEmpty();
    }

    // Add or edit a product
    static Object saveProduct(Connection db, User user, Map<String, String> data, String action) throws SQLException {
        // Orders also calls this method directly. Enforce permission here too.
        admin(user);

        // Purchase an existing product
        if (action.equals("add") && data.containsKey("product_id")) {
            return purchaseProduct(db, user, data,
                id(data, "product_id"), money(data, "cost"));
        }
        String name = field(data, "name");
        long category = id(data, "category_id");
        long supplier = id(data, "supplier_id");
        BigDecimal cost = money(data, "cost");
        BigDecimal price = money(data, "price");
        int alarm = quantity(data, "alarm", 0);
        // Selling price must not be lower than purchase cost
        if (price.compareTo(cost) < 0)
            throw new Problem(400, "Selling price must be at least the purchase cost.");
        // Prevent concurrent duplicate product creation
        try (Statement statement = db.createStatement()) {
            statement.execute("LOCK TABLE IMS_PRODUCT IN EXCLUSIVE MODE");
        }
        // A product is identified by its normalized name and category.
        // Different purchase suppliers and costs belong to orders and batches.
        List<Map<String, Object>> matches = rows(db, """
            SELECT id, unit
            FROM IMS_PRODUCT
            WHERE active = 1 AND LOWER(TRIM(name)) = LOWER(TRIM(?))
            AND category_id = ?
            """, name, category);
        // Add a new product or purchase an existing match
        if (action.equals("add")) {
            if (matches.size() > 1)
                throw new Problem(409, "Multiple products match. Select the exact product in the purchase order.");
            String unit = field(data, "unit");
            if (!List.of("pcs", "kg", "L").contains(unit))
                throw new Problem(400, "Choose pcs, kg, or L.");
            long product;
            if (matches.isEmpty()) {
                product = insert(db, """
                    INSERT INTO IMS_PRODUCT
                        (name, category_id, supplier_id, cost, price, alarm, unit)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, name, category, supplier,
                         cost, price, alarm, unit);
            } else {
                product = number(matches.get(0), "id").longValueExact();
                if (!unit.equals(matches.get(0).get("unit"))) {
                    throw new Problem(409, "This product already uses a different base unit. Select the existing product.");
                }
            }
            return purchaseProduct(db, user, data, product, cost);
        }
        // Edit an existing product
        long product = id(data, "id");
        // Prevent duplicate active products
        for (Map<String, Object> row : matches) {
            if (number(row, "id").longValueExact() != product)
                throw new Problem(409, "Another active product already has this name and category.");
        }
        int changed = update(db, """
            UPDATE IMS_PRODUCT
            SET name = ?, category_id = ?, supplier_id = ?, cost = ?, price = ?, alarm = ?
            WHERE id = ? AND active = 1
            """, name, category, supplier, cost, price, alarm, product);
        if (changed != 1)
            throw new Problem(404, "Active product not found.");

        // Update maximum stock limits for shops
        for (String key : new TreeSet<>(data.keySet())) {
            if (!key.startsWith("max_stock_"))
                continue;
            long shop = Long.parseLong(key.substring("max_stock_".length()));
            Integer limit = data.get(key).isBlank()
                ? null : quantity(data, key, 1);
            Inventory.setShopMaximum(db, product, shop, limit);
        }
        return ok();
    }

    // Create a purchase order for a product
    static String purchaseLine(Connection db, Map<String, String> data) throws SQLException {
        BigDecimal cost = money(data,"cost");
        BigDecimal price = money(data,"price");
        if (price.compareTo(cost) < 0)
            throw new Problem(400,"Selling price must be at least the purchase cost.");
        long product;
        if (data.containsKey("product_id")) {
            product=id(data,"product_id");
        } else {
            var catalog=new HashMap<>(data);
            catalog.remove("alarm");
            product=purchaseProductId(db,catalog);
        }
        String quantity = field(data,"quantity");
        String packageSize = data.getOrDefault("units_per_package","").trim();
        if (!packageSize.isEmpty()) {
            var packages = Inventory.productQuantity("pcs",quantity);
            var size = Inventory.productQuantity("kg",packageSize);
            quantity = packages.multiply(size).toPlainString();
            packageSize = size.toPlainString();
        }
        String unit=(String)one(db,"SELECT unit FROM IMS_PRODUCT WHERE id=? AND active=1",product).get("unit");
        var count = Inventory.productQuantity(unit,quantity);
        String expiry = data.getOrDefault("expiry_date","").trim();
        if (!expiry.isEmpty()) expiry = Orders.purchaseExpiry(expiry).toString();
        BigDecimal alarmValue=Inventory.stockLimit(unit,data.get("alarm"));
        String alarm=alarmValue==null ? "" : alarmValue.toPlainString();
        return String.join(",",Long.toString(product),count.toPlainString(),cost.toPlainString(),
            expiry,price.toPlainString(),alarm,packageSize);
    }

    private static long purchaseProductId(Connection db, Map<String, String> data) throws SQLException {
        String name = field(data,"name");
        long category = id(data,"category_id");
        long supplier = id(data,"supplier_id");
        String unit = field(data,"unit");
        if (!List.of("pcs","kg","L").contains(unit))
            throw new Problem(400,"Choose pcs, kg, or L.");
        lockProductCatalog(db);
        var matches = matchingProducts(db,name,category,supplier);
        if (matches.size() > 1)
            throw new Problem(409,"Multiple products match. Select the exact product in the purchase order.");
        if (matches.isEmpty()) {
            return insert(db,"""
                INSERT INTO IMS_PRODUCT (name,category_id,supplier_id,cost,price,alarm,unit)
                VALUES (?,?,?,?,?,?,?)
                """,name,category,supplier,money(data,"cost"),money(data,"price"),data.getOrDefault("alarm","").isBlank() ? 0 : quantity(data,"alarm",0),unit);
        }
        long product = number(matches.get(0),"id").longValueExact();
        if (!unit.equals(one(db,"SELECT unit FROM IMS_PRODUCT WHERE id=?",product).get("unit")))
            throw new Problem(409,"This product already uses a different base unit. Select the existing product.");
        return product;
    }

    private static void lockProductCatalog(Connection db) throws SQLException {
        try (Statement statement = db.createStatement()) {
            statement.execute("LOCK TABLE IMS_PRODUCT IN EXCLUSIVE MODE");
        }
    }

    private static List<Map<String,Object>> matchingProducts(Connection db,String name,long category,long supplier)
            throws SQLException {
        return rows(db,"""
            SELECT id FROM IMS_PRODUCT
            WHERE active=1 AND LOWER(TRIM(name))=LOWER(TRIM(?)) AND category_id=? AND supplier_id=?
            """,name,category,supplier);
    }

    private static Object purchaseProduct( Connection db, User user, Map<String, String> data, long product, BigDecimal cost) throws SQLException {
        var warehouses = rows(db, """
            SELECT id
            FROM IMS_SHOP
            WHERE active = 1 AND warehouse = 1
            """);
        // Exactly one active warehouse is required
        if (warehouses.size() != 1)
            throw new Problem(409, "Set up a single active warehouse before purchasing products.");
        long shop = number(warehouses.get(0), "id").longValueExact();
        long supplier = id(data, "supplier_id");
        BigDecimal count = Inventory.productQuantity(
            db, product, field(data, "quantity"));
        String expiry = data.getOrDefault("expiry_date", "").trim();
        if (!expiry.isEmpty())
            expiry = java.sql.Date.valueOf(expiry).toString();
        return Orders.create(db, user, "PURCHASE", Map.of(
            "shop_id", Long.toString(shop),
            "supplier_id", Long.toString(supplier),
            "payment", data.getOrDefault("payment", "CASH"),
            "due_date", data.getOrDefault("due_date", ""),
            "items", product + ","
                + count.toPlainString() + ","
                + cost.toPlainString() + ","
                + expiry
        ));
    }

    // Merge products of the same name, category and base unit.
    static Object mergeDuplicates(Connection db, long keep) throws SQLException {
        try (Statement statement = db.createStatement()) {
            statement.execute("LOCK TABLE IMS_PRODUCT IN EXCLUSIVE MODE");
        }

        Map<String, Object> product = one(db, """
            SELECT name, category_id, unit
            FROM IMS_PRODUCT WHERE id = ? AND active = 1
            """, keep);

        List<Map<String, Object>> duplicates = rows(db, """
            SELECT id FROM IMS_PRODUCT
            WHERE active = 1 AND id <> ?
            AND LOWER(TRIM(name)) = LOWER(TRIM(?))
            AND category_id = ? AND unit = ?
            ORDER BY id
            """, keep, product.get("name"), product.get("category_id"), product.get("unit"));

        if (duplicates.isEmpty())
            throw new Problem(409, "No matching active duplicates remain.");

        // Validate every source before moving stock. Pending documents retain their own product IDs.
        for (Map<String, Object> duplicate : duplicates) {
            long duplicateId = number(duplicate, "id").longValueExact();
            if (!rows(db, """
                SELECT l.product_id FROM IMS_ORDER_ITEMS l
                JOIN IMS_ORDERS o ON o.id = l.order_id
                WHERE l.product_id = ? AND o.received_at IS NULL AND o.cancelled_at IS NULL
                UNION ALL
                SELECT l.product_id FROM IMS_TRANSFER_DETAIL l
                JOIN IMS_TRANSFER t ON t.id = l.transfer_id
                WHERE l.product_id = ? AND t.status = 'PENDING'
                """, duplicateId, duplicateId).isEmpty())
                throw new Problem(409, "Complete or cancel pending orders and transfers before merging.");

            // The existing composite purchase FK forbids changing a purchased batch's product_id.
            // A separate, reviewed migration must preserve the original purchase product ID first.
            if (!rows(db, """
                SELECT id FROM IMS_PRODUCT_BATCH
                WHERE product_id = ? AND quantity > 0 AND purchase_order_id IS NOT NULL
                """, duplicateId).isEmpty() && !purchaseOriginMigrationReady(db))
                throw new Problem(409, "Purchased batches require the purchase-origin migration before merging.");
        }

        // Server commits the entire merge or rolls it back on any error.
        for (Map<String, Object> duplicate : duplicates) {
            long duplicateId = number(duplicate, "id").longValueExact();
            mergeStock(db, keep, duplicateId);
            update(db, "UPDATE IMS_PRODUCT SET active = 0 WHERE id = ?", duplicateId);
        }
        return Map.of("message", "Duplicates merged into product #" + keep + ".");
    }

    // The approved migration replaces the old purchase/product foreign key.
    private static boolean purchaseOriginMigrationReady(Connection db) throws SQLException {
        return !rows(db, """
            SELECT 1 FROM user_constraints
            WHERE table_name = 'IMS_PRODUCT_BATCH'
              AND constraint_name = 'IMS_BATCH_ORIGIN_FK'
              AND status = 'ENABLED' AND validated = 'VALIDATED'
            """).isEmpty();
    }

    // Merge stock per shop, preserving batch IDs, supplier, cost, expiry and purchase history.
    static void mergeStock(Connection db, long keep, long duplicateId) throws SQLException {
        List<Map<String, Object>> locations = rows(db, """
            SELECT shop_id FROM IMS_STOCK WHERE product_id = ?
            UNION
            SELECT shop_id FROM IMS_PRODUCT_BATCH WHERE product_id = ? AND quantity > 0
            ORDER BY shop_id
            """, duplicateId, duplicateId);

        for (Map<String, Object> location : locations) {
            long shop = number(location, "shop_id").longValueExact();
            // Keep zero balances in inactive shops as history; never move positive stock there.
            var shopRow = one(db, "SELECT active FROM IMS_SHOP WHERE id = ? FOR UPDATE", shop);
            var stock = rows(db, """
                SELECT quantity, location, max_quantity, stock_alarm
                FROM IMS_STOCK WHERE shop_id = ? AND product_id = ? FOR UPDATE
                """, shop, duplicateId);

            if (stock.isEmpty())
                throw new Problem(409, "Reconcile the duplicate product's stock and batches before merging.");
            Map<String, Object> source = stock.get(0);
            BigDecimal count = number(source, "quantity");

            if (number(shopRow, "active").intValue() != 1) {
                if (count.signum() != 0 || !rows(db, """
                    SELECT id FROM IMS_PRODUCT_BATCH
                    WHERE shop_id = ? AND product_id = ? AND quantity > 0
                    """, shop, duplicateId).isEmpty())
                    throw new Problem(409, "Resolve stock in inactive locations before merging.");
                continue;
            }

            // Create missing opening batches before changing any balance.
            Batches.synchronize(db, shop, duplicateId);
            Batches.synchronize(db, shop, keep);

            var existing = rows(db, """
                SELECT quantity, location, max_quantity, stock_alarm
                FROM IMS_STOCK WHERE shop_id = ? AND product_id = ? FOR UPDATE
                """, shop, keep);

            if (existing.isEmpty()) {
                update(db, """
                    INSERT INTO IMS_STOCK (shop_id, product_id, quantity, location, max_quantity, stock_alarm)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, shop, keep, count, source.get("location"), source.get("max_quantity"), source.get("stock_alarm"));
            } else {
                Map<String, Object> target = existing.get(0);
                Object mergedLocation = mergeSetting(target, source, "location");
                Object mergedMaximum = mergeSetting(target, source, "max_quantity");
                Object mergedAlarm = mergeSetting(target, source, "stock_alarm");
                BigDecimal total = number(target, "quantity").add(count);
                if (mergedMaximum != null && total.compareTo(new BigDecimal(mergedMaximum.toString())) > 0)
                    throw new Problem(409, "Adjust the maximum stock limit before merging.");

                update(db, """
                    UPDATE IMS_STOCK
                    SET quantity = ?, location = ?, max_quantity = ?, stock_alarm = ?, updated_at = SYSDATE
                    WHERE shop_id = ? AND product_id = ?
                    """, total, mergedLocation, mergedMaximum, mergedAlarm, shop, keep);
            }

            // Active lots keep their identity and all purchase and supplier metadata.
            // Fully exhausted lots remain with the archived product for historical reports.
            update(db, """
                UPDATE IMS_PRODUCT_BATCH SET product_id = ?
                WHERE shop_id = ? AND product_id = ? AND quantity > 0
                """, keep, shop, duplicateId);

            // Keep the original stock row for audit/history, but its balance is now zero.
            update(db, """
                UPDATE IMS_STOCK SET quantity = 0, updated_at = SYSDATE
                WHERE shop_id = ? AND product_id = ?
                """, shop, duplicateId);
        }
    }

    // A shop has only one stock row per product. Do not discard conflicting settings.
    private static Object mergeSetting(Map<String, Object> target, Map<String, Object> source, String key) {
        Object kept = target.get(key);
        Object moved = source.get(key);
        if (kept != null && moved != null && !kept.equals(moved))
            throw new Problem(409, "Reconcile conflicting stock " + key + " settings before merging.");
        return kept == null ? moved : kept;
    }
}
