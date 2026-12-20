
package com.inventory;

import java.sql.*;
import java.util.*;

import java.math.BigDecimal;
import java.util.List;
import static com.inventory.Server.*;

class Inventory {

    // Main method
    static Object run(Connection db, User user,
                      String action, Map<String, String> data)
                      throws SQLException {

        staff(user);

        if (action.equals("list")) {

            if ("1".equals(data.get("warehouse"))) {
                return warehouseList(db);
            }

            return list(db);
        }

        if (action.equals("detail")) return locations(db,id(data,"product_id"));
        if (action.equals("report")) {
            admin(user);
            return rows(db,"""
                SELECT h.name location,p.name product,s.quantity current_stock,p.unit,
                       s.max_quantity maximum_stock,s.stock_alarm low_stock_alarm
                FROM IMS_STOCK s JOIN IMS_SHOP h ON h.id=s.shop_id JOIN IMS_PRODUCT p ON p.id=s.product_id
                WHERE s.quantity<0 OR s.max_quantity<0 OR s.stock_alarm<0
                   OR s.quantity>s.max_quantity OR s.stock_alarm>s.max_quantity
                ORDER BY h.name,p.name
                """);
        }
        if (action.equals("location-limits")) {
            admin(user);
            return saveLocationLimits(db,data);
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


    static void installLocationLimits(Connection db) throws SQLException {
        if (!rows(db,"SELECT constraint_name FROM user_constraints WHERE constraint_name='IMS_STOCK_MAX_QTY_CK'").isEmpty())
            update(db,"ALTER TABLE IMS_STOCK DROP CONSTRAINT IMS_STOCK_MAX_QTY_CK");
        if (rows(db,"SELECT constraint_name FROM user_constraints WHERE constraint_name='IMS_STOCK_MAX_NONNEG_CK'").isEmpty())
            update(db,"ALTER TABLE IMS_STOCK ADD CONSTRAINT IMS_STOCK_MAX_NONNEG_CK CHECK(max_quantity>=0) ENABLE NOVALIDATE");
        if (rows(db,"SELECT constraint_name FROM user_constraints WHERE constraint_name='IMS_STOCK_POSITIVE_MAX_CK'").isEmpty())
            update(db,"ALTER TABLE IMS_STOCK ADD CONSTRAINT IMS_STOCK_POSITIVE_MAX_CK CHECK(max_quantity>0) ENABLE NOVALIDATE");
        for (String definition : List.of("IMS_STOCK MAX_QUANTITY","IMS_STOCK STOCK_ALARM",
                                        "IMS_TRANSFER_DETAIL STOCK_ALARM","IMS_ORDER_ITEMS PURCHASE_STOCK_ALARM")) {
            String[] names = definition.split(" ");
            var column = one(db,"SELECT data_scale FROM user_tab_columns WHERE table_name=? AND column_name=?",names[0],names[1]);
            if (number(column,"data_scale").intValue()<3)
                update(db,"ALTER TABLE " + names[0] + " MODIFY (" + names[1] + " NUMBER(15,3))");
        }
        Orders.installDdl(db,"ALTER TABLE IMS_SALE_RETURN ADD (RESTOCKED NUMBER(1) DEFAULT 0 NOT NULL CHECK(restocked IN (0,1)))");
    }

    private static Object locations(Connection db,long product) throws SQLException {
        one(db,"SELECT id FROM IMS_PRODUCT WHERE id=? AND active=1",product);
        return rows(db,"""
            SELECT h.id shop_id,h.name location,h.warehouse,p.unit,NVL(s.quantity,0) current_stock,
                   NVL((SELECT SUM(b.quantity) FROM IMS_PRODUCT_BATCH b WHERE b.shop_id=h.id AND b.product_id=p.id
                        AND b.quantity>0 AND b.sale_price IS NOT NULL AND (b.expiry_date IS NULL OR b.expiry_date>=TRUNC(SYSDATE))),0) sellable_quantity,
                   s.stock_alarm low_stock_alarm,s.max_quantity maximum_stock,
                   CASE WHEN s.max_quantity IS NOT NULL THEN GREATEST(s.max_quantity-NVL(s.quantity,0),0) END remaining_capacity,
                   CASE WHEN NVL(s.quantity,0)>s.max_quantity THEN 'Over Limit'
                        WHEN NVL(s.quantity,0)=0 THEN 'Out of Stock'
                        WHEN s.quantity=s.max_quantity THEN 'At Maximum'
                        WHEN s.quantity<=s.stock_alarm THEN 'Low Stock' ELSE 'In Stock' END stock_status
            FROM IMS_SHOP h CROSS JOIN IMS_PRODUCT p
            LEFT JOIN IMS_STOCK s ON s.shop_id=h.id AND s.product_id=p.id
            WHERE h.active=1 AND p.id=? ORDER BY h.warehouse DESC,h.name,h.id
            """,product);
    }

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
        BigDecimal value=decimal(text.strip(),"stock limit");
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

    private static Object correctStock(Connection db, User user, Map<String, String> data) throws SQLException {
        if (!"1".equals(data.get("confirmed"))) throw new Problem(400, "Confirm the stock correction.");
        long product = id(data, "product_id");
        long shop = id(data, "shop_id");
        lock(db, product);
        lockActiveShop(db, shop);
        var current = number(one(db, """
            SELECT quantity FROM IMS_STOCK WHERE shop_id=? AND product_id=? FOR UPDATE
            """, shop, product), "quantity");
        var expected = decimal(field(data,"expected_stock"),"expected stock");
        if (current.compareTo(expected) != 0)
            throw new Problem(409, "Stock changed. Reopen Stock Management before confirming.");
        String reason = field(data, "reason").strip();
        if (reason.isEmpty() || reason.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 450)
            throw new Problem(400, "Enter a short reason for the stock correction.");
        if (!"reduce".equals(data.get("mode"))) throw new Problem(400, "Choose a correction type.");
        return DamagedProducts.add(db, user, Map.of("product_id", Long.toString(product),
            "shop_id", Long.toString(shop), "quantity", field(data, "quantity"),
            "reason", "Stock reduction: " + reason));
    }

    // Show warehouse stock
    static Object warehouseList(Connection db)
                                throws SQLException {

        String sql = """
            WITH stocked_batches AS (
                SELECT id,shop_id,product_id,supplier_id,unit_cost,sale_price,
                       ROW_NUMBER() OVER (PARTITION BY shop_id,product_id ORDER BY arrived_at NULLS FIRST,id) fifo_position
                FROM IMS_PRODUCT_BATCH
                WHERE quantity > 0
            )
            SELECT h.id shop_id,
                   h.name shop,
                   p.id product_id,
                   p.name product,p.unit,
                   c.name category,
                   v.name supplier,
                   b.id active_batch,
                   b.unit_cost cost,
                   b.sale_price price,
                   NVL(s.quantity, 0) quantity,
                   NVL((SELECT SUM(lot.quantity) FROM IMS_PRODUCT_BATCH lot
                        WHERE lot.shop_id=h.id AND lot.product_id=p.id AND lot.quantity>0
                          AND lot.sale_price IS NOT NULL
                          AND (lot.expiry_date IS NULL OR lot.expiry_date>=TRUNC(SYSDATE))),0) sellable_quantity,
                   s.max_quantity,
                   CASE WHEN s.max_quantity IS NOT NULL THEN GREATEST(s.max_quantity-NVL(s.quantity,0),0) END remaining_capacity,
                   TO_CHAR((
                       SELECT MIN(b.expiry_date) FROM IMS_PRODUCT_BATCH b
                       WHERE b.shop_id = h.id AND b.product_id = p.id AND b.quantity > 0
                   ), 'YYYY-MM-DD') earliest_expiry_date,
                   s.location,
                   s.stock_alarm alarm,
                   TO_CHAR(s.updated_at,
                   'YYYY-MM-DD HH24:MI:SS') updated_at,

                   CASE
                       WHEN s.product_id IS NULL
                           THEN 'Not stocked'
                       WHEN s.quantity > s.max_quantity
                           THEN 'Over Limit'
                       WHEN s.quantity = 0
                           THEN 'Out of stock'
                       WHEN s.quantity = s.max_quantity
                           THEN 'At Maximum'
                       WHEN s.quantity <= s.stock_alarm
                           THEN 'Low stock'
                       ELSE 'In stock'
                   END stock_status

            FROM IMS_SHOP h
            CROSS JOIN IMS_PRODUCT p
            LEFT JOIN IMS_CATEGORY c ON c.id = p.category_id
            LEFT JOIN stocked_batches b ON b.shop_id=h.id AND b.product_id=p.id AND b.fifo_position=1
            LEFT JOIN IMS_SUPPLIER v ON v.id=CASE WHEN b.id IS NULL THEN p.supplier_id ELSE b.supplier_id END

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
            """;

        return rows(db, sql);
    }


    // Show all stock
    static Object list(Connection db)
                       throws SQLException {

        String sql = """
            SELECT s.shop_id,
                   h.name shop,
                   s.product_id,
                   p.name product,p.unit,
                   s.quantity,
                   s.max_quantity,
                   s.location,
                   s.stock_alarm alarm,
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
            """;

        return rows(db, sql);
    }


    // Delete stock record
    static Object delete(Connection db,
                         Map<String, String> data)
                         throws SQLException {

        long product = id(data, "product_id");
        long shop = id(data, "shop_id");

        lock(db, product);
        lockActiveShop(db, shop);

        String sql = "DELETE FROM IMS_STOCK "
                   + "WHERE shop_id = ? "
                   + "AND product_id = ? "
                   + "AND quantity = 0";

        int deleted = update(db, sql, shop, product);

        if (deleted == 0) {

            String check = "SELECT product_id "
                         + "FROM IMS_STOCK "
                         + "WHERE shop_id = ? "
                         + "AND product_id = ?";

            if (rows(db, check, shop, product).isEmpty()) {

                throw new Problem(404,
                    "Stock record not found.");
            }

            throw new Problem(409,
                "Stock quantity must be zero.");
        }

        return Map.of("message",
            "Stock record deleted from this location.");
    }


    // Edit stock information
    static Object edit(Connection db, User user,
                       Map<String, String> data)
                       throws SQLException {

        long product = id(data, "product_id");
        long shop = id(data, "shop_id");

        if (data.containsKey("quantity"))
            throw new Problem(400,"Stock quantity can only change through stock transactions.");
        lock(db,product);
        lockActiveShop(db, shop);

        String location = data.get("location");

        if (data.containsKey("alarm") || data.containsKey("max_quantity") || data.containsKey("clear_max_quantity"))
            throw new Problem(400,"Use Product Details → Locations to change stock limits.");
        int changed=update(db,"UPDATE IMS_STOCK SET location=?,updated_at=SYSDATE WHERE shop_id=? AND product_id=?",
            location,shop,product);

        if (changed == 0) throw new Problem(404,"Stock record not found for this location.");

        return ok();
    }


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




    // Lock product
    static void lock(Connection db, long product)
                     throws SQLException {

        String sql = "SELECT id, cost, price "
                   + "FROM IMS_PRODUCT "
                   + "WHERE id = ? AND active = 1 "
                   + "FOR UPDATE";

        one(db, sql, product);
    }


    // Lock active shop
    static void lockActiveShop(Connection db, long shop)
                               throws SQLException {

        String sql = "SELECT id FROM IMS_SHOP "
                   + "WHERE id = ? AND active = 1 "
                   + "FOR UPDATE";

        one(db, sql, shop);
    }


    // Add stock
    static java.math.BigDecimal productQuantity(Connection db, long product, String value) throws SQLException {
        var item = one(db, "SELECT unit FROM IMS_PRODUCT WHERE id=? AND active=1", product);
        return productQuantity((String) item.get("unit"), value);
    }

    static java.math.BigDecimal productQuantity(String unit, String value) {
        var amount = decimal(value,"quantity").stripTrailingZeros();
        int decimals = unit.equals("pcs") ? 0 : 3;
        if (amount.signum() <= 0 || amount.scale() > decimals
                || amount.precision() - amount.scale() > 9) {
            throw new Problem(400, unit.equals("pcs")
                ? "Quantity in pcs must be a positive whole number."
                : "Quantity in " + unit + " must be positive with up to three decimal places.");
        }
        return amount;
    }

    static void add(Connection db, long shop,
                    long product, java.math.BigDecimal quantity)
                    throws SQLException {

        if (quantity.signum()<=0) throw new Problem(400,"Stock increase must be positive.");
        lockActiveShop(db, shop);
        checkCapacity(db,shop,product,quantity,null,"added");

        String sql = "UPDATE IMS_STOCK "
                   + "SET quantity = quantity + ?, "
                   + "updated_at = SYSDATE "
                   + "WHERE shop_id = ? "
                   + "AND product_id = ?";

        int result = update(db, sql,
                            quantity, shop, product);

        if (result == 0) {

            String insertSql = "INSERT INTO IMS_STOCK "
                             + "(shop_id, product_id, quantity) "
                             + "VALUES (?, ?, ?)";

            update(db, insertSql, shop, product, quantity);
        }
    }


    // Remove stock
    static void remove(Connection db, long shop,
                       long product, java.math.BigDecimal quantity)
                       throws SQLException {

        String sql = "UPDATE IMS_STOCK "
                   + "SET quantity = quantity - ?, "
                   + "updated_at = SYSDATE "
                   + "WHERE shop_id = ? "
                   + "AND product_id = ? "
                   + "AND quantity >= ?";

        if (quantity.signum()<=0) throw new Problem(400,"Stock deduction must be positive.");
        int result = update(db, sql,
                            quantity, shop,
                            product, quantity);

        if (result == 0) {

            throw new Problem(409,
                "Insufficient stock at this shop for product "
                + product + ".");
        }
    }
}
