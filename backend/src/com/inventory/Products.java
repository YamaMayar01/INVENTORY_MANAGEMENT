
package com.inventory;

import java.sql.*;
import java.util.*;
import java.math.BigDecimal;

import static com.inventory.Server.*;

class Products {

    // Main method
    static Object run(Connection db, User user,
                      String action, Map<String, String> data)
                      throws SQLException {

        if (action.equals("options")) {
            return options(db, user);
        }

        if (action.equals("list")) {
            return list(db, user, data);
        }

        staff(user);

        if (action.equals("batch-stock")) {
            return batchStock(db);
        }

        if (action.equals("category")) {
            admin(user);
            return category(db, data);
        }

        if (action.equals("delete-category")) {
            admin(user);
            long category = id(data,"category_id");
            try {
                if (update(db,"delete from IMS_CATEGORY where id=?",category)==0)
                    throw new Problem(404,"Category not found.");
            } catch (SQLException error) {
                if (error.getErrorCode()==2292)
                    throw new Problem(409,"Move the products or subcategories to another category before deleting this category.");
                throw error;
            }
            return Map.of("message","Category deleted.");
        }

        if (action.equals("delete")) {
            admin(user);
            return delete(db, data);
        }

        if (action.equals("merge")) {
            admin(user);

            long product = id(data, "id");

            return mergeDuplicates(db, product);
        }

        if (action.equals("restock")) {
            throw new Problem(400, "Use a stock transfer or receive a purchase order to add stock.");
        }

        if (action.equals("add")) {
            return saveProduct(db, user, data, action);
        }

        if (action.equals("correct-unit")) {
            admin(user);
            long product = id(data, "id");
            if (!"1".equals(data.get("confirmed"))) throw new Problem(400,"Confirm the quantities and per-unit prices were recorded in the corrected unit.");
            String unit = field(data, "unit");
            if (!List.of("kg", "L").contains(unit))
                throw new Problem(400, "Choose kg or L.");
            Inventory.lock(db,product);
            if (!rows(db,"""
                SELECT 1 FROM IMS_STOCK WHERE product_id=? AND (quantity>0 OR max_quantity IS NOT NULL OR stock_alarm IS NOT NULL)
                UNION ALL SELECT 1 FROM IMS_PRODUCT_BATCH WHERE product_id=?
                UNION ALL SELECT 1 FROM IMS_ORDER_ITEMS WHERE product_id=?
                UNION ALL SELECT 1 FROM IMS_TRANSFER_DETAIL WHERE product_id=?
                UNION ALL SELECT 1 FROM IMS_MOVEMENT WHERE product_id=?
                """,product,product,product,product,product).isEmpty())
                throw new Problem(409,"Products with stock, limits or transaction history require a controlled unit conversion.");
            int changed = update(db, """
                UPDATE IMS_PRODUCT SET unit = ? WHERE id = ? AND active = 1 AND unit = 'pcs'
                """, unit, product);
            if (changed != 1)
                throw new Problem(409, "Only products currently recorded in pcs can be corrected here.");
            return ok();
        }

        if (action.equals("edit")) {
            admin(user);
            lockProductCatalog(db);
            long product=id(data,"id");
            Inventory.lock(db,product);
            long category=id(data,"category_id");
            String name=field(data,"name");
            var current=one(db,"SELECT supplier_id FROM IMS_PRODUCT WHERE id=?",product);
            long supplier=number(current,"supplier_id").longValueExact();
            if (matchingProducts(db,name,category,supplier).stream().anyMatch(row->number(row,"id").longValueExact()!=product))
                throw new Problem(409,"Another active product already has this name and category for this supplier.");
            update(db,"UPDATE IMS_PRODUCT SET name=?,category_id=? WHERE id=?",name,category,product);
            return ok();
        }

        return unknown();
    }


    // Show categories, suppliers and shops
    static Object options(Connection db, User user)
                          throws SQLException {

        String sql1 = "SELECT id, name, parent_id "
                    + "FROM IMS_CATEGORY ORDER BY name";

        String sql2 = "SELECT id, name "
                    + "FROM IMS_SUPPLIER ORDER BY name";

        String sql3 = "SELECT id, name, warehouse "
                    + "FROM IMS_SHOP WHERE active = 1 "
                    + (user.customer() ? "AND warehouse = 0 " : "")
                    + "ORDER BY warehouse DESC, name";

        Object categories = rows(db, sql1);

        Object shops = rows(db, sql3);

        Map<String, Object> result = new LinkedHashMap<>();

        result.put("categories", categories);
        if (!user.customer()) result.put("suppliers", rows(db, sql2));
        result.put("shops", shops);

        return result;
    }


    // Show products
    static Object list(Connection db, User user,
                       Map<String, String> data)
                       throws SQLException {

        String query = data.getOrDefault("q", "");

        query = query.toLowerCase(Locale.ROOT);

        query = "%" + query + "%";

        if (user.customer()) {
            return customerProducts(db, data, query);
        }

        return staffProducts(db, data, query);
    }


    // Show products to customers
    static Object batchStock(Connection db) throws SQLException {
        return rows(db, """
            SELECT b.product_id,b.shop_id,h.name shop,h.warehouse,SUM(b.quantity) quantity,
                   SUM(CASE WHEN b.sale_price IS NOT NULL AND (b.expiry_date IS NULL OR b.expiry_date >= TRUNC(SYSDATE))
                            THEN b.quantity ELSE 0 END) sellable_quantity,
                   s.stock_alarm alarm,s.max_quantity,
                   MIN(CASE WHEN b.quantity>0 THEN b.sale_price END) minimum_sale_price,
                   MAX(CASE WHEN b.quantity>0 THEN b.sale_price END) maximum_sale_price
            FROM IMS_PRODUCT_BATCH b
            JOIN IMS_SHOP h ON h.id=b.shop_id AND h.active=1
            JOIN IMS_PRODUCT p ON p.id=b.product_id AND p.active=1
            LEFT JOIN IMS_STOCK s ON s.shop_id=b.shop_id AND s.product_id=b.product_id
            GROUP BY b.product_id,b.shop_id,h.name,h.warehouse,s.stock_alarm,p.alarm,s.max_quantity
            HAVING SUM(b.quantity)>0 OR MAX(s.product_id) IS NOT NULL
            UNION ALL
            SELECT s.product_id,s.shop_id,h.name,h.warehouse,s.quantity,s.quantity,
                   s.stock_alarm,s.max_quantity,
                   GREATEST(p.cost,p.price),GREATEST(p.cost,p.price)
            FROM IMS_STOCK s
            JOIN IMS_SHOP h ON h.id=s.shop_id AND h.active=1
            JOIN IMS_PRODUCT p ON p.id=s.product_id AND p.active=1
            WHERE NOT EXISTS (
                SELECT 1 FROM IMS_PRODUCT_BATCH b
                WHERE b.shop_id=s.shop_id AND b.product_id=s.product_id
            )
            ORDER BY shop,product_id
            """);
    }

    static Object customerProducts(Connection db,
                                    Map<String, String> data,
                                    String query)
                                    throws SQLException {

        String sql = """
            WITH available_batches AS (
                SELECT b.product_id,b.sale_price,b.quantity active_quantity,
                       SUM(b.quantity) OVER (PARTITION BY b.product_id) quantity,
                       ROW_NUMBER() OVER (
                           PARTITION BY b.product_id ORDER BY b.arrived_at NULLS FIRST,b.id
                       ) fifo_position
                FROM IMS_PRODUCT_BATCH b
                JOIN IMS_SHOP h ON h.id=b.shop_id
                WHERE h.active=1 AND h.warehouse=0 AND b.quantity>0 AND b.sale_price IS NOT NULL
                AND (b.expiry_date IS NULL OR b.expiry_date >= TRUNC(SYSDATE))
            )
            SELECT p.id,p.name,c.name category,b.sale_price price,p.unit,
                   b.active_quantity,b.quantity
            FROM available_batches b
            JOIN IMS_PRODUCT p ON p.id=b.product_id
            JOIN IMS_CATEGORY c ON c.id=p.category_id
            WHERE b.fifo_position=1 AND p.active=1
            AND (? = 0 OR EXISTS (
                SELECT 1 FROM IMS_PRODUCT_BATCH lot
                JOIN IMS_SHOP location ON location.id=lot.shop_id AND location.active=1 AND location.warehouse=0
                WHERE lot.product_id=p.id AND lot.shop_id=? AND lot.quantity>0
                AND lot.sale_price IS NOT NULL
                AND (lot.expiry_date IS NULL OR lot.expiry_date >= TRUNC(SYSDATE))
            ))
            AND LOWER(p.name) LIKE ?
            AND (? = 0 OR p.category_id IN (SELECT id FROM IMS_CATEGORY START WITH id = ? CONNECT BY NOCYCLE PRIOR id = parent_id))

            ORDER BY p.name,p.id
            """;

        long category = data.containsKey("category_id") ? id(data, "category_id") : 0;
        long shop = data.containsKey("shop_id") ? id(data, "shop_id") : 0;
        return rows(db, sql, shop, shop, query, category, category);
    }


    // Show products to admin and employee
    static Object staffProducts(Connection db,
                                Map<String, String> data,
                                String query)
                                throws SQLException {

        String sql = """
            SELECT p.id,
                   p.name,
                   p.category_id,
                   p.unit,
                   c.name category,
                   p.supplier_id,
                   v.name supplier,
                   p.cost,
                   p.price,
                   p.alarm,

                   NVL(
                       (SELECT SUM(quantity)
                        FROM IMS_STOCK s
                        WHERE s.product_id = p.id),
                       0
                   ) stock

            FROM IMS_PRODUCT p

            JOIN IMS_CATEGORY c
                ON c.id = p.category_id

            JOIN IMS_SUPPLIER v
                ON v.id = p.supplier_id

            WHERE p.active = 1

            AND LOWER(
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
                     WHERE s.product_id = p.id),
                    0
                )
            ) LIKE ?
            """;


        // Filter by category
        if (data.containsKey("category_id")) {

            long category = id(data, "category_id");

            sql = sql + " AND p.category_id IN (SELECT id FROM IMS_CATEGORY "
                      + " START WITH id = ? CONNECT BY NOCYCLE PRIOR id = parent_id) "
                      + " ORDER BY p.name";

            return rows(db, sql, query, category);
        }

        sql = sql + " ORDER BY p.name";

        return rows(db, sql, query);
    }


    // Add new category
    static Object category(Connection db,
                           Map<String, String> data)
                           throws SQLException {

        String name = field(data, "name").strip();

        Long parent = null;

        String parentId =
            data.getOrDefault("parent_id", "");

        if (!parentId.isBlank()) {

            parent = id(data, "parent_id");
        }

        if (name.isEmpty()) {
            throw new Problem(400, "Enter a category name.");
        }

        // Serialize category writes until the request commits or rolls back.
        try (var statement = db.createStatement()) {
            statement.execute("LOCK TABLE IMS_CATEGORY IN SHARE ROW EXCLUSIVE MODE");
        }
        if (!rows(db, "SELECT id FROM IMS_CATEGORY WHERE LOWER(TRIM(name)) = LOWER(?)", name).isEmpty()) {
            throw new Problem(409, "A category with this name already exists.");
        }

        String sql = "INSERT INTO IMS_CATEGORY "
                   + "(name, parent_id) VALUES (?, ?)";

        update(db, sql, name, parent);

        return ok();
    }


    // Delete product
    static Object delete(Connection db,
                         Map<String, String> data)
                         throws SQLException {

        long product = id(data, "id");

        Inventory.lock(db, product);


        // Check stock
        String sql = "SELECT quantity FROM IMS_STOCK "
                   + "WHERE product_id = ? "
                   + "AND quantity > 0";

        if (!rows(db, sql, product).isEmpty()) {

            throw new Problem(409,
                "Stock must be zero before archiving this product.");
        }


        // Check open purchases
        if (!rows(db,"""
            SELECT 1 FROM IMS_ORDER_ITEMS l JOIN IMS_ORDERS o ON o.id=l.order_id
            WHERE l.product_id=? AND o.received_at IS NULL AND o.cancelled_at IS NULL
            UNION ALL
            SELECT 1 FROM IMS_TRANSFER_DETAIL l JOIN IMS_TRANSFER t ON t.id=l.transfer_id
            WHERE l.product_id=? AND t.status='PENDING'
            """,product,product).isEmpty()) {

            throw new Problem(409,
                "Complete or cancel the open orders and transfers for this product before archiving it.");
        }


        // Deactivate product
        String deleteSql = "UPDATE IMS_PRODUCT "
                         + "SET active = 0 WHERE id = ?";

        update(db, deleteSql, product);

        return ok();
    }


    // Check open purchase orders
    static boolean hasOpenPurchase(Connection db,
                                   long product)
                                   throws SQLException {

        String sql = """
            SELECT l.product_id

            FROM IMS_ORDER_ITEMS l

            JOIN IMS_ORDERS o
                ON o.id = l.order_id

            WHERE l.product_id = ?
            AND o.kind = 'PURCHASE'
            AND o.received_at IS NULL
            """;

        if (rows(db, sql, product).isEmpty()) {
            return false;
        }

        return true;
    }


    static Object saveProduct(Connection db, User user,
                              Map<String, String> data,
                              String action)
                              throws SQLException {

        if (action.equals("add") && data.containsKey("product_id")) {
            long product = id(data, "product_id");
            BigDecimal cost = money(data, "cost");
            if (data.containsKey("price")) {
                BigDecimal price = money(data, "price");
                if (price.compareTo(cost) < 0)
                    throw new Problem(400, "Selling price must be at least the purchase cost.");
            }
            return purchaseProduct(db, user, data, product, cost);
        }

        String name = field(data, "name");

        long category = id(data, "category_id");

        long supplier = id(data, "supplier_id");

        BigDecimal cost = money(data, "cost");

        BigDecimal price = money(data, "price");

        int alarm = quantity(data, "alarm", 0);


        // Check selling price
        if (price.compareTo(cost) < 0) {

            throw new Problem(400,
                "Selling price must be at least the purchase cost.");
        }


        if (action.equals("add")) {
            return purchaseProduct(db,user,data,purchaseProductId(db,data),cost);
        }

        lockProductCatalog(db);
        var matches = matchingProducts(db,name,category,supplier);

        // Edit existing product
        long product = id(data, "id");


        // Check duplicate products
        for (Map<String, Object> row : matches) {

            long otherProduct =
                number(row, "id").longValueExact();

            if (otherProduct != product) {

                throw new Problem(409,
                    "Another active product already has this name, category and supplier.");
            }
        }


        String updateSql = """
            UPDATE IMS_PRODUCT

            SET name = ?,
                category_id = ?,
                supplier_id = ?,
                cost = ?,
                price = ?,
                alarm = ?

            WHERE id = ?
            AND active = 1
            """;

        update(db, updateSql,
               name, category, supplier,
               cost, price, alarm, product);
        for (String key : new TreeSet<>(data.keySet())) {
            if (!key.startsWith("max_stock_")) continue;
            long shop = Long.parseLong(key.substring("max_stock_".length()));
            Integer limit = data.get(key).isBlank() ? null : quantity(data, key, 1);
            Inventory.setShopMaximum(db, product, shop, limit);
        }

        return ok();
    }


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

    private static Object purchaseProduct(Connection db, User user, Map<String, String> data,
                                          long product, BigDecimal cost) throws SQLException {
        long shop;
        if (data.containsKey("product_id") && data.containsKey("shop_id")) {
            shop = id(data, "shop_id");
        } else {
            var warehouses = rows(db, "SELECT id FROM IMS_SHOP WHERE active=1 AND warehouse=1");
            if (warehouses.size() != 1)
                throw new Problem(409, "Set up a single active warehouse before purchasing products.");
            shop = number(warehouses.get(0), "id").longValueExact();
        }
        long supplier = id(data, "supplier_id");
        BigDecimal count = Inventory.productQuantity(db, product, field(data, "quantity"));
        String expiry = data.getOrDefault("expiry_date", "").trim();
        if (!expiry.isEmpty()) expiry = java.sql.Date.valueOf(expiry).toString();
        return Orders.create(db, user, "PURCHASE", Map.of(
            "shop_id", Long.toString(shop),
            "supplier_id", Long.toString(supplier),
            "payment", data.getOrDefault("payment", "CASH"),
            "due_date", data.getOrDefault("due_date", ""),
            "items", product + "," + count.toPlainString() + "," + cost.toPlainString() + "," + expiry + "," + data.getOrDefault("price", "")
        ));
    }

    // Merge duplicate products
    static Object mergeDuplicates(Connection db,
                                  long keep)
                                  throws SQLException {

        try (Statement statement = db.createStatement()) {
            statement.execute("LOCK TABLE IMS_PRODUCT IN EXCLUSIVE MODE");
        }


        // Get main product
        String sql = """
            SELECT name, unit,
                   category_id,
                   supplier_id,
                   cost,
                   price,
                   alarm

            FROM IMS_PRODUCT

            WHERE id = ?
            AND active = 1
            """;

        Map<String, Object> product =
            one(db, sql, keep);


        // Find identical products
        String duplicateSql = """
            SELECT id FROM IMS_PRODUCT

            WHERE active = 1
            AND id <> ?
            AND LOWER(TRIM(name)) = LOWER(TRIM(?))
            AND category_id = ?
            AND supplier_id = ?
            AND cost = ?
            AND price = ?
            AND alarm = ?
            AND unit = ?

            ORDER BY id
            """;

        List<Map<String, Object>> duplicates =
            rows(db, duplicateSql,
                 keep,
                 product.get("name"),
                 product.get("category_id"),
                 product.get("supplier_id"),
                 product.get("cost"),
                 product.get("price"),
                 product.get("alarm"),
                 product.get("unit"));


        // Check duplicates
        if (duplicates.isEmpty()) {

            throw new Problem(409,
                "No matching active duplicates remain.");
        }


        // Merge each duplicate
        for (Map<String, Object> duplicate : duplicates) {

            long duplicateId =
                number(duplicate, "id").longValueExact();
            if (!rows(db,"SELECT product_id FROM IMS_STOCK WHERE product_id=? AND quantity>0",duplicateId).isEmpty()
                    || !rows(db,"SELECT l.product_id FROM IMS_ORDER_ITEMS l JOIN IMS_ORDERS o ON o.id=l.order_id WHERE l.product_id=? AND o.received_at IS NULL AND o.cancelled_at IS NULL",duplicateId).isEmpty()
                    || !rows(db,"SELECT l.product_id FROM IMS_TRANSFER_DETAIL l JOIN IMS_TRANSFER t ON t.id=l.transfer_id WHERE l.product_id=? AND t.status='PENDING'",duplicateId).isEmpty())
                throw new Problem(409,"Resolve stock and pending transactions before merging this product.");


            // Check open purchase
            if (hasOpenPurchase(db, duplicateId)) {

                throw new Problem(409,
                    "Receive the open purchase order for duplicate product "
                    + duplicateId + " before merging.");
            }


            // Transfer stock
            mergeStock(db, keep, duplicateId);


            // Set duplicate stock to zero
            String stockSql = """
                UPDATE IMS_STOCK
                SET quantity = 0,
                    updated_at = SYSDATE
                WHERE product_id = ?
                """;

            update(db, stockSql, duplicateId);


            // Deactivate duplicate product
            String productSql = """
                UPDATE IMS_PRODUCT
                SET active = 0
                WHERE id = ?
                """;

            update(db, productSql, duplicateId);
        }

        return Map.of(
            "message", "Duplicates merged into product #" + keep + "."
        );
    }


    // Merge stock records
    static void mergeStock(Connection db,
                           long keep, long duplicateId)
                           throws SQLException {

        String sql = """
            SELECT shop_id, quantity, location
            FROM IMS_STOCK
            WHERE product_id = ?
            """;

        List<Map<String, Object>> stocks =
            rows(db, sql, duplicateId);


        for (Map<String, Object> stock : stocks) {

            long shop =
                number(stock, "shop_id").longValueExact();

            BigDecimal count = number(stock, "quantity");

            Object location = stock.get("location");


            // Add quantity to main product
            Inventory.add(db, shop, keep, count);


            // Copy location if empty
            String updateSql = """
                UPDATE IMS_STOCK
                SET location = ?
                WHERE shop_id = ?
                AND product_id = ?
                AND location IS NULL
                """;

            update(db, updateSql, location, shop, keep);
        }
    }
}
