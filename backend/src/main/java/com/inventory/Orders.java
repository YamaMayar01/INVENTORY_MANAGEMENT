
package com.inventory;

import java.sql.*;
import java.sql.Date;
import java.util.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

import static com.inventory.Server.*;

class Orders {

    // Main method
    static Object run(Connection db, User user,
                      String kind, String action,
                      Map<String, String> data)
                      throws SQLException {

        if (kind.equals("PURCHASE")) {
            staff(user);
        }

        if (action.equals("list")) {
            return list(db, user, kind);
        }

        if (action.equals("detail")) {
            return detail(db, user, kind, data);
        }

        if (action.equals("add")) {
            return create(db, user, kind, data);
        }

        if (action.equals("receive") &&
            kind.equals("PURCHASE")) {

            return receive(db, data);
        }

        if (action.equals("pay") &&
            kind.equals("SALE")) {

            return pay(db, user, data);
        }

        return unknown();
    }


    // Get customer filter
    static long customerFilter(User user) {

        if (user.customer()) {
            return user.id();
        }

        return 0;
    }


    // Show orders
    static Object list(Connection db, User user,
                       String kind) throws SQLException {

        long customer = customerFilter(user);

        String sql = """
            SELECT o.id,
                   h.name shop,
                   c.name customer,
                   v.name supplier,
                   a.name recorded_by,
                   o.created_at,
                   o.received_at,
                   o.total,
                   o.paid,
                   o.total - o.paid balance,
                   o.payment,
                   o.discount,
                   o.due_date

            FROM IMS_ORDERS o

            JOIN IMS_SHOP h
                ON h.id = o.shop_id

            JOIN IMS_ACCOUNT a
                ON a.id = o.actor_id

            LEFT JOIN IMS_ACCOUNT c
                ON c.id = o.customer_id

            LEFT JOIN IMS_SUPPLIER v
                ON v.id = o.supplier_id

            WHERE o.kind = ?
            AND (? = 0 OR o.customer_id = ?)

            ORDER BY o.id DESC
            """;

        return rows(db, sql, kind, customer, user.id());
    }


    // Show order details
    static Object detail(Connection db, User user,
                         String kind, Map<String, String> data)
                         throws SQLException {

        long order = id(data, "id");

        long customer = customerFilter(user);

        String sql = """
            SELECT o.id,
                   o.kind,
                   h.name shop,
                   c.name customer,
                   v.name supplier,
                   o.total,
                   o.paid,
                   o.total - o.paid balance,
                   o.discount,
                   o.created_at,
                   o.received_at,
                   o.payment,
                   o.due_date

            FROM IMS_ORDERS o

            JOIN IMS_SHOP h
                ON h.id = o.shop_id

            LEFT JOIN IMS_ACCOUNT c
                ON c.id = o.customer_id

            LEFT JOIN IMS_SUPPLIER v
                ON v.id = o.supplier_id

            WHERE o.id = ?
            AND o.kind = ?
            AND (? = 0 OR o.customer_id = ?)
            """;

        Object header = one(db, sql,
                            order, kind, customer, user.id());


        // Get products
        String productSql = """
            SELECT product_name name,
                   quantity,
                   unit_price,
                   total_price subtotal

            FROM V_ORDER_DETAILS
            WHERE order_id = ?
            ORDER BY product_name
            """;

        Object products = rows(db, productSql, order);


        // Get payments
        String paymentSql = """
            SELECT amount, created_at
            FROM IMS_PAYMENT
            WHERE order_id = ?
            ORDER BY id
            """;

        Object payments = rows(db, paymentSql, order);


        Map<String, Object> result = new LinkedHashMap<>();

        result.put("order", header);
        result.put("products", products);
        result.put("payments", payments);

        return result;
    }


    // Receive purchased products
    static Object receive(Connection db,
                          Map<String, String> data)
                          throws SQLException {

        long order = id(data, "id");

        String sql = """
            SELECT shop_id, received_at
            FROM IMS_ORDERS
            WHERE id = ?
            AND kind = 'PURCHASE'
            FOR UPDATE
            """;

        Map<String, Object> header = one(db, sql, order);


        // Check if already received
        if (header.get("received_at") != null) {

            throw new Problem(409, "Already received.");
        }

        long shop = number(header, "shop_id").longValue();


        // Get purchased products
        String productSql = """
            SELECT product_id, quantity, unit_cost
            FROM IMS_ORDER_ITEMS
            WHERE order_id = ?
            ORDER BY product_id
            """;

        for (Map<String, Object> line :
             rows(db, productSql, order)) {

            long product =
                number(line, "product_id").longValue();

            int count =
                number(line, "quantity").intValue();

            Inventory.lock(db, product);

            Inventory.add(db, shop, product, count);
            Inventory.recordIncomingCost(db, shop, product, count, number(line, "unit_cost"));
        }


        // Update order
        String updateSql = """
            UPDATE IMS_ORDERS
            SET received_at = SYSDATE,
                paid = total
            WHERE id = ?
            """;

        update(db, updateSql, order);

        return ok();
    }


    // Pay customer credit
    static Object pay(Connection db, User user,
                      Map<String, String> data)
                      throws SQLException {

        long order = id(data, "id");

        long customer = customerFilter(user);

        String sql = """
            SELECT total, paid
            FROM IMS_ORDERS
            WHERE kind = 'SALE'
            AND id = ?
            AND (? = 0 OR customer_id = ?)
            FOR UPDATE
            """;

        Map<String, Object> header =
            one(db, sql, order, customer, user.id());

        BigDecimal amount = money(data, "amount");

        BigDecimal total = number(header, "total");

        BigDecimal paid = number(header, "paid");

        BigDecimal balance = total.subtract(paid);


        // Check payment amount
        if (amount.signum() <= 0) {

            throw new Problem(400,
                "Amount must be within the unpaid balance.");
        }

        if (amount.compareTo(balance) > 0) {

            throw new Problem(400,
                "Amount must be within the unpaid balance.");
        }


        // Update paid amount
        String updateSql = """
            UPDATE IMS_ORDERS
            SET paid = paid + ?
            WHERE id = ?
            """;

        update(db, updateSql, amount, order);


        // Save payment
        String paymentSql = """
            INSERT INTO IMS_PAYMENT
            (order_id, amount, actor_id)
            VALUES (?, ?, ?)
            """;

        update(db, paymentSql, order, amount, user.id());

        return ok();
    }


    // Create new sale or purchase
    static Object create(Connection db, User user,
                         String kind, Map<String, String> data)
                         throws SQLException {

        boolean sale = kind.equals("SALE");

        long shop;
        if (sale) {
            shop = id(data,"shop_id");
        } else {
            var warehouses = rows(db,"select id from IMS_SHOP where active=1 and warehouse=1");
            if (warehouses.size()!=1)
                throw new Problem(409,"Set up one active warehouse before creating a purchase order.");
            shop = number(warehouses.get(0),"id").longValueExact();
        }

        Long customer = null;
        Long supplier = null;

        BigDecimal percent = BigDecimal.ZERO;

        String payment = null;

        Date due = null;


        // Sale information
        if (sale) {

            checkShop(db, shop);

            if (user.customer()) {
                customer = user.id();
            } else {
                customer = id(data, "customer_id");
            }

            percent = getDiscount(db, customer);

            if (user.customer()) {
                payment = "CREDIT";
            } else {
                payment = field(data, "payment");
                payment = payment.toUpperCase(Locale.ROOT);
            }


            // Check payment type
            if (!payment.equals("CASH") &&
                !payment.equals("CREDIT")) {

                throw new IllegalArgumentException();
            }


            // Credit due date
            if (payment.equals("CREDIT")) {

                if (user.customer()) {

                    LocalDate date = LocalDate.now();
                    date = date.plusDays(7);

                    due = Date.valueOf(date);

                } else {

                    String date = field(data, "due_date");

                    due = Date.valueOf(date);
                }
            }

        } else {

            // Purchase information
            supplier = id(data, "supplier_id");
        }


        // Create order
        String sql = """
            INSERT INTO IMS_ORDERS
            (kind, shop_id, supplier_id,
             customer_id, actor_id, payment, due_date)

            VALUES (?, ?, ?, ?, ?, ?, ?)
            """;

        long order = insert(db, sql,
                            kind, shop, supplier,
                            customer, user.id(),
                            payment, due);


        // Get order products
        Map<Long, String[]> items = getItems(data, sale);


        // Add products and calculate total
        BigDecimal total = addItems(
            db, items, order, shop, sale, supplier
        );

        Inventory.lockActiveShop(db, shop);


        // Calculate discount
        BigDecimal discount = total.multiply(percent);

        discount = discount.movePointLeft(2);

        discount = discount.setScale(2, RoundingMode.HALF_UP);

        total = total.subtract(discount);


        // Calculate paid amount
        BigDecimal paid = BigDecimal.ZERO;

        if ("CASH".equals(payment)) {
            paid = total;
        }


        // Update order totals
        String updateSql = """
            UPDATE IMS_ORDERS
            SET total = ?,
                discount = ?,
                paid = ?,
                received_at =
                    CASE
                        WHEN kind = 'SALE' THEN SYSDATE
                        ELSE received_at
                    END
            WHERE id = ?
            """;

        update(db, updateSql,
               total, discount, paid, order);


        // Record cash payment
        if (paid.signum() > 0) {

            String paymentSql = """
                INSERT INTO IMS_PAYMENT
                (order_id, amount, actor_id)
                VALUES (?, ?, ?)
                """;

            update(db, paymentSql,
                   order, paid, user.id());
        }


        // Return result
        Map<String, Object> result = new LinkedHashMap<>();

        result.put("id", order);
        result.put("total", total);
        result.put("discount", discount);
        result.put("paid", paid);

        return result;
    }


    // Check retail shop
    static void checkShop(Connection db, long shop)
                          throws SQLException {

        String sql = """
            SELECT warehouse
            FROM IMS_SHOP
            WHERE id = ?
            AND active = 1
            """;

        Map<String, Object> row = one(db, sql, shop);

        int warehouse = number(row, "warehouse").intValue();

        if (warehouse == 1) {

            throw new Problem(400,
                "Select a retail shop for a sale.");
        }
    }


    // Get customer discount
    static BigDecimal getDiscount(Connection db, long customer)
                                  throws SQLException {

        String sql = """
            SELECT F_DISCOUNT(id) discount
            FROM IMS_ACCOUNT
            WHERE id = ?
            AND role = 'CUSTOMER'
            AND active = 1
            """;

        Map<String, Object> account =
            one(db, sql, customer);

        BigDecimal discount = number(account, "discount");

        return discount;
    }


    // Read products from frontend
    static Map<Long, String[]> getItems(
        Map<String, String> data, boolean sale) {

        String text = field(data, "items");

        String[] lines = text.split("\\R");

        if (lines.length > 100) {

            throw new Problem(400,
                "Maximum 100 products per order.");
        }

        Map<Long, String[]> items = new TreeMap<>();

        int requiredParts;

        if (sale) {
            requiredParts = 2;
        } else {
            requiredParts = 3;
        }


        for (String line : lines) {

            String[] parts = line.strip().split(",", -1);

            if (parts.length != requiredParts) {

                throw new Problem(400,
                    "Check order lines.");
            }

            long product = id(
                Map.of("product", parts[0]), "product"
            );


            // Check duplicate product
            if (items.containsKey(product)) {

                throw new Problem(400,
                    "Add each product once.");
            }

            items.put(product, parts);
        }

        return items;
    }


    // Add products to order
    static BigDecimal addItems(
        Connection db,
        Map<Long, String[]> items,
        long order,
        long shop,
        boolean sale,
        Long supplier) throws SQLException {

        BigDecimal total = BigDecimal.ZERO;


        for (Long product : items.keySet()) {

            String[] parts = items.get(product);

            int count = quantity(
                Map.of("quantity", parts[1]),
                "quantity", 1
            );


            // Get product information
            String sql = """
                SELECT price, supplier_id
                FROM IMS_PRODUCT
                WHERE id = ?
                AND active = 1
                FOR UPDATE
                """;

            Map<String, Object> row = one(db, sql, product);

            BigDecimal unit;
            BigDecimal cost;


            if (sale) {

                unit = number(row, "price");

                cost = Inventory.stockCost(db, shop, product);

                Inventory.remove(db, shop, product, count);

            } else {

                long productSupplier =
                    number(row, "supplier_id").longValue();

                if (productSupplier != supplier) {

                    throw new Problem(400,
                        "A product does not belong to this supplier.");
                }

                unit = money(
                    Map.of("price", parts[2]), "price"
                );

                cost = unit;
            }


            // Insert order product
            String insertSql = """
                INSERT INTO IMS_ORDER_ITEMS
                (order_id, product_id,
                 quantity, unit_price, unit_cost)

                VALUES (?, ?, ?, ?, ?)
                """;

            update(db, insertSql,
                   order, product, count, unit, cost);


            // Calculate subtotal
            BigDecimal subtotal =
                unit.multiply(BigDecimal.valueOf(count));

            total = total.add(subtotal);
        }

        return total;
    }
}
