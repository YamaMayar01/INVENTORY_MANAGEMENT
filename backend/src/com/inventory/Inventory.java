package com.inventory;

import java.math.BigDecimal;
import java.sql.*;
import java.util.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

import static com.inventory.Server.*;

class Inventory {

    // Route inventory requests after checking staff access.
    static Object run(Connection db, User user, String action, Map<String, String> data)
            throws SQLException {

        staff(user);

        if (action.equals("list")) {
            return "1".equals(data.get("warehouse")) ? warehouseList(db) : list(db);
        }

        if (action.equals("delete")) {
            admin(user);
            return delete(db, data);
        }

        if (action.equals("correct-stock")) {
            admin(user);
            return correctStock(db, user, data);
        }

        if (action.equals("edit")) {
            return edit(db, user, data);
        }

        return unknown();
    }

    // Confirm a stock reduction and use the existing damaged-products transaction.
    private static Object correctStock(Connection db, User user, Map<String, String> data) throws SQLException {
        if (!"1".equals(data.get("confirmed"))) {
            throw new Problem(400, "Confirm the stock correction.");
        }
        long product = id(data, "product_id");
        long shop = id(data, "shop_id");
        lock(db, product);
        lockActiveShop(db, shop);
        BigDecimal current = number(one(db, """
            SELECT quantity FROM IMS_STOCK WHERE shop_id=? AND product_id=? FOR UPDATE
            """, shop, product), "quantity");
        BigDecimal expected = new BigDecimal(field(data, "expected_stock"));
        if (current.compareTo(expected) != 0) {
            throw new Problem(409, "Stock changed. Reopen Stock Management before confirming.");
        }

        String reason = field(data, "reason").strip();
        if (reason.isEmpty() || reason.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 450) {
            throw new Problem(400, "Enter a short reason for the stock correction.");
        }
        if (!"reduce".equals(data.get("mode"))) {
            throw new Problem(400, "Choose a correction type.");
        }
        return DamagedProducts.add(db, user, Map.of("product_id", Long.toString(product),
            "shop_id", Long.toString(shop), "quantity", field(data, "quantity"),
            "reason", "Stock reduction: " + reason));
    }

    // List active warehouse products, including products not yet stocked.
    static Object warehouseList(Connection db) throws SQLException {
        return rows(db, """
            SELECT h.id shop_id,
                   h.name shop,
                   p.id product_id,
                   p.name product,p.unit,
                   c.name category,
                   v.name supplier,
                   p.cost cost,
                   p.price,
                   NVL(s.quantity, 0) quantity,
                   s.max_quantity,
                   TO_CHAR((
                       SELECT MIN(b.expiry_date) FROM IMS_PRODUCT_BATCH b
                       WHERE b.shop_id = h.id AND b.product_id = p.id AND b.quantity > 0
                   ), 'YYYY-MM-DD') earliest_expiry_date,
                   s.location,
                   COALESCE(s.stock_alarm,p.alarm) alarm,
                   TO_CHAR(s.updated_at,
                   'YYYY-MM-DD HH24:MI:SS') updated_at,

                   CASE
                       WHEN s.product_id IS NULL
                           THEN 'Not stocked'
                       WHEN s.quantity = 0
                           THEN 'Out of stock'
                       WHEN s.quantity <= COALESCE(s.stock_alarm,p.alarm)
                           THEN 'Low stock'
                       ELSE 'In stock'
                   END stock_status

            FROM IMS_SHOP h
            CROSS JOIN IMS_PRODUCT p
            LEFT JOIN IMS_CATEGORY c ON c.id = p.category_id
            LEFT JOIN IMS_SUPPLIER v ON v.id=p.supplier_id

            LEFT JOIN IMS_STOCK s
                ON s.shop_id = h.id
                AND s.product_id = p.id

            WHERE h.active = 1
            AND h.warehouse = 1
            AND p.active = 1

            ORDER BY
                CASE
                    WHEN NVL(s.quantity, 0) = 0 THEN 0
                    ELSE 1
                END,
                p.name, p.id
            """);
    }

    // List existing stock at active locations.
    static Object list(Connection db) throws SQLException {
        return rows(db, """
            SELECT s.shop_id,
                   h.name shop,
                   s.product_id,
                   p.name product,p.unit,
                   s.quantity,
                   s.max_quantity,
                   s.location,
                   CASE WHEN h.warehouse=1 THEN COALESCE(s.stock_alarm,p.alarm) ELSE s.stock_alarm END alarm,
                   TO_CHAR(s.updated_at,
                   'YYYY-MM-DD HH24:MI:SS') updated_at

            FROM IMS_STOCK s

            JOIN IMS_SHOP h
                ON h.id = s.shop_id

            JOIN IMS_PRODUCT p
                ON p.id = s.product_id

            WHERE h.active = 1
            AND p.active = 1

            ORDER BY h.name, p.name
            """);
    }

    // Delete a stock record only when its quantity is zero.
    static Object delete(Connection db, Map<String, String> data) throws SQLException {

        long product = id(data, "product_id");
        long shop = id(data, "shop_id");

        lock(db, product);
        lockActiveShop(db, shop);

        String sql = "DELETE FROM IMS_STOCK "
                   + "WHERE shop_id = ? "
                   + "AND product_id = ? "
                   + "AND quantity = 0";

        if (update(db, sql, shop, product) == 0) {
            String check = "SELECT product_id "
                         + "FROM IMS_STOCK "
                         + "WHERE shop_id = ? "
                         + "AND product_id = ?";

            // Distinguish a missing stock record from a nonzero quantity.
            if (rows(db, check, shop, product).isEmpty()) {
                throw new Problem(404, "Stock record not found.");
            }
            throw new Problem(409, "Stock quantity must be zero.");
        }

        return Map.of("message", "Stock record deleted from this location.");
    }

    // Edit stock metadata without directly changing its quantity.
    static Object edit(Connection db, User user, Map<String, String> data) throws SQLException {

        long product = id(data, "product_id");
        long shop = id(data, "shop_id");

        if (data.containsKey("quantity"))
            throw new Problem(400, "Stock quantity can only change through stock transactions.");
        lock(db, product);
        lockActiveShop(db, shop);

        String location = data.get("location");

        String max = data.getOrDefault("max_quantity", "");
        Integer limit = max.isBlank() ? null : quantity(data, "max_quantity", 1);

        // Set or clear a maximum only for an active retail shop.
        int setLimit = limit != null || "1".equals(data.get("clear_max_quantity")) ? 1 : 0;
        if (setLimit == 1) {
            requireRetailShop(db, shop);
        }
        String timestamp = getTimestamp(data);
        Integer alarm = data.containsKey("alarm") ? quantity(data, "alarm", 0) : null;

        // Update only the supplied metadata fields.
        String sql = """
            UPDATE IMS_STOCK
            SET location = CASE WHEN ? = 1 THEN ? ELSE location END,
                max_quantity = CASE WHEN ? = 1 THEN ? ELSE max_quantity END,
                stock_alarm = COALESCE(?, stock_alarm),
                updated_at = COALESCE(
                    TO_DATE(?, 'YYYY-MM-DD HH24:MI:SS'),
                    SYSDATE
                )
            WHERE shop_id = ?
            AND product_id = ?
            """;

        int changed = update(db, sql, data.containsKey("location") ? 1 : 0, location,
                setLimit, limit, alarm, timestamp, shop, product);
        if (changed == 0) {
            throw new Problem(404, "Stock record not found for this location.");
        }

        return ok();
    }

    // Set the maximum for an active retail shop, inserting a zero-stock record if needed.
    static void setShopMaximum(Connection db, long product, long shop, Integer limit) throws SQLException {
        requireRetailShop(db, shop);
        int changed = update(db, """
            UPDATE IMS_STOCK SET max_quantity=?, updated_at=SYSDATE
            WHERE shop_id=? AND product_id=?
            """, limit, shop, product);
        if (changed == 0 && limit != null) {
            update(db, """
                INSERT INTO IMS_STOCK (shop_id,product_id,quantity,max_quantity)
                VALUES (?,?,0,?)
                """, shop, product, limit);
        }
    }

    private static void requireRetailShop(Connection db, long shop) throws SQLException {
        one(db, "SELECT id FROM IMS_SHOP WHERE id=? AND active=1 AND warehouse=0 FOR UPDATE", shop);
    }

    // Convert the supplied local date and time to the Oracle query format.
    static String getTimestamp(Map<String, String> data) {
        if (!data.containsKey("updated_at")) {
            return null;
        }

        try {
            LocalDateTime time = LocalDateTime.parse(field(data, "updated_at"));
            DateTimeFormatter format = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");
            return time.format(format);
        } catch (DateTimeParseException error) {
            throw new Problem(400, "Enter a valid Updated At date and time.");
        }
    }

    // Lock an active product for the current transaction.
    static void lock(Connection db, long product) throws SQLException {
        one(db, "SELECT id, cost, price "
                + "FROM IMS_PRODUCT "
                + "WHERE id = ? AND active = 1 "
                + "FOR UPDATE", product);
    }

    // Lock an active shop for the current transaction.
    static void lockActiveShop(Connection db, long shop) throws SQLException {
        one(db, "SELECT id FROM IMS_SHOP "
                + "WHERE id = ? AND active = 1 "
                + "FOR UPDATE", shop);
    }

    // Validate quantity using the active product's base unit.
    static Object saveLocationLimits(Connection db,Map<String,String> data) throws SQLException {
        long product=id(data,"product_id"),shop=id(data,"shop_id");
        lock(db,product);
        lockActiveShop(db,shop);
        String unit=(String)one(db,"SELECT unit FROM IMS_PRODUCT WHERE id=?",product).get("unit");
        var rows=rows(db,"SELECT quantity,max_quantity,stock_alarm,location FROM IMS_STOCK WHERE shop_id=? AND product_id=? FOR UPDATE",shop,product);
        var existing=rows.isEmpty() ? Map.<String,Object>of() : rows.get(0);
        BigDecimal current=existing.isEmpty() ? BigDecimal.ZERO : number(existing,"quantity");
        BigDecimal maximum=data.containsKey("maximum_stock") ? maximumStock(unit,data.get("maximum_stock"))
            : existing.get("max_quantity")==null ? null : number(existing,"max_quantity");
        BigDecimal alarm=data.containsKey("low_stock_alarm") ? stockLimit(unit,data.get("low_stock_alarm"))
            : existing.get("stock_alarm")==null ? null : number(existing,"stock_alarm");
        String location=data.containsKey("location") ? data.get("location").strip() : (String)existing.get("location");
        validateLocationLimits(current,alarm,maximum,unit);
        if (location!=null && location.length()>120) throw new Problem(400,"Location must be at most 120 characters.");
        int changed=update(db,"""
            UPDATE IMS_STOCK SET stock_alarm=?,max_quantity=?,location=?,updated_at=SYSDATE WHERE shop_id=? AND product_id=?
            """,alarm,maximum,location,shop,product);
        if (changed==0 && (alarm!=null || maximum!=null || (location!=null && !location.isBlank())))
            update(db,"INSERT INTO IMS_STOCK(shop_id,product_id,quantity,stock_alarm,max_quantity,location) VALUES(?,?,0,?,?,?)",
                shop,product,alarm,maximum,location);
        return ok();
    }

    static BigDecimal maximumStock(String unit,String text) {
        BigDecimal limit=stockLimit(unit,text);
        if (limit!=null && limit.signum()==0)
            throw new Problem(400,"Maximum Stock must be positive. Leave it blank for Unlimited.");
        return limit;
    }

    static BigDecimal stockLimit(String unit,String text) {
        if (text==null || text.isBlank()) return null;
        BigDecimal value=new BigDecimal(text.strip());
        return value.signum()==0 ? BigDecimal.ZERO : productQuantity(unit,value.toPlainString());
    }

    static void validateLocationLimits(BigDecimal current,BigDecimal alarm,BigDecimal maximum,String unit) {
        if (maximum!=null && maximum.compareTo(current)<0) {
            String amount=current.stripTrailingZeros().toPlainString() + " " + unit;
            throw new Problem(400,"Maximum Stock cannot be less than Current Stock. Current Stock is "
                + amount + ". Enter a maximum quantity of at least " + amount + ".");
        }
        validateLimits(alarm,maximum);
    }

    static void validateLimits(BigDecimal alarm,BigDecimal maximum) {
        if (alarm!=null && maximum!=null && alarm.compareTo(maximum)>0)
            throw new Problem(400,"Low Stock Alarm cannot exceed Maximum Stock.");
    }

    static void checkTransferCapacity(Connection db,long shop,long product,BigDecimal quantity,BigDecimal newAlarm) throws SQLException {
        checkCapacity(db,shop,product,quantity,newAlarm,"transferred");
    }

    static void checkCapacity(Connection db,long shop,long product,BigDecimal quantity,BigDecimal newAlarm,String operation)
            throws SQLException {
        var stock=rows(db,"SELECT quantity,max_quantity,stock_alarm FROM IMS_STOCK WHERE shop_id=? AND product_id=? FOR UPDATE",shop,product);
        if (stock.isEmpty() || stock.get(0).get("max_quantity")==null) return;
        var current=stock.get(0);
        BigDecimal maximum=number(current,"max_quantity");
        BigDecimal alarm=newAlarm!=null ? newAlarm : current.get("stock_alarm")==null ? null : number(current,"stock_alarm");
        validateLimits(alarm,maximum);
        BigDecimal capacity=maximum.subtract(number(current,"quantity")).max(BigDecimal.ZERO);
        if (quantity.compareTo(capacity)>0) {
            String name=(String)one(db,"SELECT name FROM IMS_PRODUCT WHERE id=?",product).get("name");
            throw new Problem(409,name + ": only " + capacity.stripTrailingZeros().toPlainString()
                + " additional units can be " + operation + " at this location.");
        }
    }

    static BigDecimal productQuantity(Connection db, long product, String value) throws SQLException {
        var item = one(db, "SELECT unit FROM IMS_PRODUCT WHERE id=? AND active=1", product);
        return productQuantity((String) item.get("unit"), value);
    }

    // Pieces must be whole numbers; other units allow up to three decimals.
    static BigDecimal productQuantity(String unit, String value) {
        BigDecimal amount = new BigDecimal(value).stripTrailingZeros();
        boolean wholeUnits = unit.equals("pcs");
        int decimals = wholeUnits ? 0 : 3;
        if (amount.signum() <= 0 || amount.scale() > decimals
                || amount.precision() - amount.scale() > 9) {
            throw new Problem(400, wholeUnits
                ? "Quantity in pcs must be a positive whole number."
                : "Quantity in " + unit + " must be positive with up to three decimal places.");
        }
        return amount;
    }

    // Add to existing stock or create a new stock record.
    static void add(Connection db, long shop, long product, BigDecimal quantity) throws SQLException {

        lockActiveShop(db, shop);

        String sql = "UPDATE IMS_STOCK "
                   + "SET quantity = quantity + ?, "
                   + "updated_at = SYSDATE "
                   + "WHERE shop_id = ? "
                   + "AND product_id = ?";

        if (update(db, sql, quantity, shop, product) == 0) {
            String insertSql = "INSERT INTO IMS_STOCK "
                             + "(shop_id, product_id, quantity) "
                             + "VALUES (?, ?, ?)";

            update(db, insertSql, shop, product, quantity);
        }
    }

    // Add stock and store the supplied maximum quantity.
    static void addWithLimit(Connection db, long shop, long product, BigDecimal count, int limit)
            throws SQLException {

        lockActiveShop(db, shop);

        String sql = "UPDATE IMS_STOCK "
                   + "SET quantity = quantity + ?, "
                   + "max_quantity = ?, "
                   + "updated_at = SYSDATE "
                   + "WHERE shop_id = ? "
                   + "AND product_id = ?";

        if (update(db, sql, count, limit, shop, product) == 0) {
            String insertSql = "INSERT INTO IMS_STOCK "
                             + "(shop_id, product_id, "
                             + "quantity, max_quantity) "
                             + "VALUES (?, ?, ?, ?)";

            update(db, insertSql, shop, product, count, limit);
        }
    }

    // Remove stock only when the recorded quantity is sufficient.
    static void remove(Connection db, long shop, long product, BigDecimal quantity) throws SQLException {

        String sql = "UPDATE IMS_STOCK "
                   + "SET quantity = quantity - ?, "
                   + "updated_at = SYSDATE "
                   + "WHERE shop_id = ? "
                   + "AND product_id = ? "
                   + "AND quantity >= ?";

        if (update(db, sql, quantity, shop, product, quantity) == 0) {
            throw new Problem(409, "Insufficient stock at this shop for product " + product + ".");
        }
    }
}
