package com.inventory;

import java.sql.*;
import java.sql.Date;
import java.util.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

import static com.inventory.Server.*;

class Orders {

    // Keep transaction ownership with the caller when auto-commit is already off.
    // Otherwise this dispatcher owns the transaction for the operation.
    static Object run(Connection db, User user, String kind, String action,
                      Map<String, String> data) throws SQLException {
        if (kind == null || !Set.of("SALE", "PURCHASE").contains(kind)) {
            throw new Problem(400, "Invalid order type.");
        }
        if (action == null) throw new Problem(400, "Invalid order action.");
        if (user.customer()) {
            if (!kind.equals("SALE") || !Set.of("list", "detail", "add").contains(action)) {
                throw new Problem(403, "You are not allowed to perform this action.");
            }
        } else {
            staff(user);
        }
        if (Set.of("list", "detail").contains(action)) {
            return dispatch(db, user, kind, action, data);
        }

        boolean ownsTransaction = db.getAutoCommit();
        Savepoint savepoint = null;
        if (ownsTransaction) db.setAutoCommit(false);
        else savepoint = db.setSavepoint();
        boolean finished = false;
        try {
            Object result = dispatch(db, user, kind, action, data);
            if (ownsTransaction) db.commit();
            finished = true;
            return result;
        } catch (SQLException | RuntimeException | Error failure) {
            try {
                if (ownsTransaction) db.rollback();
                else db.rollback(savepoint);
                finished = true;
            } catch (SQLException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
                // A failed rollback leaves the connection unsafe for reuse.
                try { db.close(); }
                catch (SQLException closeFailure) { failure.addSuppressed(closeFailure); }
            }
            throw failure;
        } finally {
            // Enabling auto-commit can commit pending work: only restore after
            // a successful commit or rollback.
            if (ownsTransaction && finished) db.setAutoCommit(true);
        }
    }

    private static Date parseReviewDate(String value, String label) {
        try {
            if (value == null || !value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                throw new java.time.format.DateTimeParseException("Invalid date", "", 0);
            }
            java.time.LocalDate date = java.time.LocalDate.parse(value);
            if (date.getYear() < 1) {
                throw new java.time.format.DateTimeParseException("Invalid year", value, 0);
            }
            return Date.valueOf(date);
        } catch (java.time.format.DateTimeParseException ex) {
            throw new Problem(400, label + " must be a valid date (YYYY-MM-DD).");
        }
    }



    // Internal dispatcher
    private static Object dispatch(Connection db, User user,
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

        if (kind.equals("PURCHASE") && action.equals("add-product-lines")) {
            return createPurchase(db, user, data);
        }

        if (kind.equals("PURCHASE") && Set.of("add-product", "add-product-with-unit").contains(action)) {
            staff(user);
            return Products.saveProduct(db, user, data, "add");
        }

        if (action.equals("receive") &&
            kind.equals("PURCHASE")) {

            return receive(db, user, data);
        }

        if (kind.equals("SALE") && action.equals("edit-due-date")) {
            admin(user);
            long order = id(data, "id");
            Date due = parseReviewDate(data.get("due_date"), "Due date");
            if (due.toLocalDate().isBefore(LocalDate.now(java.time.ZoneId.of("Asia/Kabul")))) {
                throw new Problem(400, "Due date cannot be in the past.");
            }
            int changed = update(db, """
                UPDATE IMS_ORDERS SET due_date=?
                WHERE id=? AND kind='SALE' AND payment='CREDIT'
                  AND cancelled_at IS NULL AND total>paid
                """, due, order);
            if (changed != 1) {
                throw new Problem(409, "Only credit sales with an outstanding balance can be rescheduled.");
            }
            return ok();
        }

        if (action.equals("pay")) {
            return pay(db, user, kind, data);
        }

        if (action.equals("complete") && kind.equals("SALE")) {
            staff(user);
            return complete(db, id(data,"id"));
        }
        if (action.equals("cancel")) {
            staff(user);
            int changed = update(db, """
                UPDATE IMS_ORDERS SET cancelled_at=SYSDATE
                WHERE id=? AND kind=? AND received_at IS NULL AND cancelled_at IS NULL
                AND (kind <> 'SALE' OR paid = 0)
                """, id(data,"id"), kind);
            if (changed != 1) throw new Problem(409,kind.equals("SALE") ? "Only pending sales without payments can be cancelled." : "Only pending orders can be cancelled.");
            return ok();
        }

        return unknown();
    }


    private static Object createPurchase(Connection db,User user,Map<String,String> data) throws SQLException {
        String token = UUID.fromString(field(data,"request_id")).toString();
        var existing = purchaseByRequest(db,user,token);
        if (!existing.isEmpty()) return existing.get(0);
        int count = quantity(data,"line_count",1);
        if (count > 50) throw new Problem(400,"Add at most 50 product lines.");
        long supplier = id(data,"supplier_id");
        long warehouse = id(data,"shop_id");
        one(db,"SELECT id FROM IMS_SUPPLIER WHERE id=?",supplier);
        one(db,"SELECT id FROM IMS_SHOP WHERE id=? AND active=1 AND warehouse=1",warehouse);
        Savepoint beforePurchase = db.setSavepoint();
        try {
            Map<Long,String[]> combined=new TreeMap<>();
            Map<Long,String> limitUpdates=new TreeMap<>();
            for (int index = 0; index < count; index++) {
                Map<String,String> line = new HashMap<>();
                decode(field(data,"line_" + index),line);
                if (line.containsKey("supplier_id") && id(line,"supplier_id") != supplier)
                    throw new Problem(400,"Create a separate purchase order for each supplier.");
                line.put("supplier_id",Long.toString(supplier));
                try {
                    String[] item=Products.purchaseLine(db,line).split(",",-1);
                    long product=Long.parseLong(item[0]);
                    mergePurchaseLine(combined,product,item);
                    if (line.containsKey("warehouse_maximum_stock")) {
                        admin(user);
                        String limit=line.get("warehouse_maximum_stock");
                        String earlier=limitUpdates.putIfAbsent(product,limit);
                        if (earlier!=null && !earlier.equals(limit))
                            throw new Problem(400,"Use one warehouse maximum for the same product.");
                    }
                } catch (Problem error) {
                    throw new Problem(error.status,"Product " + (index + 1) + ": " + error.getMessage());
                }
            }
            for (long product : combined.keySet()) Inventory.lock(db,product);
            Inventory.lockActiveShop(db,warehouse);
            for (var limit : limitUpdates.entrySet()) {
                Inventory.saveLocationLimits(db,Map.of("shop_id",Long.toString(warehouse),
                    "product_id",limit.getKey().toString(),"maximum_stock",limit.getValue()));
            }
            StringJoiner items=new StringJoiner("\n");
            for (String[] item : combined.values()) items.add(String.join(",",item));
            Map<String,String> order = new HashMap<>(data);
            order.put("items",items.toString());
            var result = (Map<?, ?>) create(db, user, "PURCHASE", order);
            update(db, "UPDATE IMS_ORDERS SET purchase_request_id=? WHERE id=?", token, result.get("id"));
            return result;
        } catch (SQLException error) {
            if (error.getErrorCode() != 1) throw error;
            db.rollback(beforePurchase);
            existing = purchaseByRequest(db,user,token);
            if (!existing.isEmpty()) return existing.get(0);
            throw error;
        }
    }

    static void mergePurchaseLine(Map<Long,String[]> combined,long product,String[] item) {
        String[] previous=combined.putIfAbsent(product,item);
        if (previous==null) return;
        for (int column=2;column<item.length;column++) {
            if (!previous[column].equals(item[column]))
                throw new Problem(400,"Repeated products must have the same prices, expiry, alarm and package size.");
        }
        previous[1]=new BigDecimal(previous[1]).add(new BigDecimal(item[1])).toPlainString();
    }

    private static List<Map<String,Object>> purchaseByRequest(Connection db,User user,String token) throws SQLException {
        return rows(db,"""
            SELECT id,total,paid,total-paid balance
            FROM IMS_ORDERS WHERE kind='PURCHASE' AND actor_id=? AND purchase_request_id=?
            """,user.id(),token);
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
                   o.cancelled_at,
                   CASE WHEN o.cancelled_at IS NOT NULL THEN 'CANCELLED'
                        WHEN o.received_at IS NULL THEN 'PENDING'
                        WHEN o.kind='PURCHASE' THEN 'RECEIVED' ELSE 'COMPLETED' END status,
                   o.total,
                   o.paid,
                   o.total - o.paid balance,
                   CASE WHEN o.kind = 'PURCHASE' THEN NVL(o.payment, 'CASH') ELSE o.payment END payment,
                   o.discount,
                   o.due_date,
                   CASE
                       WHEN o.due_date IS NULL THEN 'No due date'
                       WHEN TRUNC(o.due_date) < TRUNC(SYSDATE) THEN 'Overdue'
                       WHEN TRUNC(o.due_date) = TRUNC(SYSDATE) THEN 'Due today'
                       ELSE 'Not due yet'
                   END due_status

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

        var orders = rows(db, sql, kind, customer, customer);
        if (user.customer()) return orders;

        var items = rows(db, """
            SELECT o.id order_id, p.name product, l.quantity, p.unit
            FROM IMS_ORDERS o
            JOIN IMS_ORDER_ITEMS l ON l.order_id = o.id
            JOIN IMS_PRODUCT p ON p.id = l.product_id
            WHERE o.kind = ?
              AND (o.kind = 'SALE' OR o.payment = 'CREDIT')
              AND o.received_at IS NOT NULL AND o.cancelled_at IS NULL AND o.total > o.paid
            ORDER BY o.id, p.name, p.id
            """, kind);
        Map<Long, List<String>> purchases = new HashMap<>();
        for (var item : items) {
            long orderId = number(item, "order_id").longValueExact();
            String quantity = number(item, "quantity").stripTrailingZeros().toPlainString();
            purchases.computeIfAbsent(orderId, key -> new ArrayList<>())
                .add(item.get("product") + " × " + quantity + " " + item.get("unit"));
        }
        for (var order : orders) {
            long orderId = number(order, "id").longValueExact();
            if (purchases.containsKey(orderId)) order.put("items_purchased", purchases.get(orderId));
        }
        return orders;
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
                   o.cancelled_at,
                   CASE WHEN o.cancelled_at IS NOT NULL THEN 'CANCELLED'
                        WHEN o.received_at IS NULL THEN 'PENDING'
                        WHEN o.kind='PURCHASE' THEN 'RECEIVED' ELSE 'COMPLETED' END status,
                   CASE WHEN o.kind = 'PURCHASE' THEN NVL(o.payment, 'CASH') ELSE o.payment END payment,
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

        var permittedOrders = rows(db, sql, order, kind, customer, customer);
        if (permittedOrders.isEmpty()) {
            throw new Problem(404, "Order not found or unavailable.");
        }
        Object header = permittedOrders.get(0);


        // Get products
        String productSql = """
            SELECT p.name,l.quantity,p.unit,l.unit_price,ROUND(l.quantity*l.unit_price,2) subtotal,l.expiry_date
            FROM IMS_ORDER_ITEMS l JOIN IMS_PRODUCT p ON p.id=l.product_id
            WHERE l.order_id = ?
            ORDER BY p.name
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
        if (!user.customer()) {
            result.put("current_stock_settings", rows(db, """
                SELECT p.name product,p.unit,NVL(s.quantity,0) stock,
                       COALESCE(s.stock_alarm,p.alarm) low_stock_limit,s.max_quantity maximum_stock
                FROM IMS_ORDER_ITEMS l
                JOIN IMS_ORDERS o ON o.id=l.order_id
                JOIN IMS_PRODUCT p ON p.id=l.product_id
                LEFT JOIN IMS_STOCK s ON s.shop_id=o.shop_id AND s.product_id=p.id
                WHERE o.id=? ORDER BY p.name,p.id
                """, order));
        }
        if (kind.equals("SALE") && !user.customer()) {
            result.put("batch_allocations",rows(db,"""
                SELECT b.batch_id,b.product_id,p.name product,b.quantity,p.unit,b.unit_cost,
                       v.name supplier,
                       b.quantity - NVL((SELECT SUM(r.quantity) FROM IMS_SALE_RETURN r
                          WHERE r.order_id=b.order_id AND r.product_id=b.product_id
                            AND r.batch_id=b.batch_id),0) returnable_quantity
                FROM IMS_SALES_BATCH b JOIN IMS_PRODUCT p ON p.id=b.product_id
                JOIN IMS_PRODUCT_BATCH lot ON lot.id=b.batch_id
                LEFT JOIN IMS_SUPPLIER v ON v.id=lot.supplier_id
                WHERE b.order_id=? ORDER BY p.name,b.batch_id
                """,order));
            result.put("returns", SaleReturns.list(db, order));
        }

        return result;
    }


    // Receive purchased products
    static Object receive(Connection db, User user,
                          Map<String, String> data)
                          throws SQLException {

        long order = id(data, "id");

        String sql = """
            SELECT shop_id, received_at, cancelled_at, supplier_id, payment, total, paid
            FROM IMS_ORDERS
            WHERE id = ?
            AND kind = 'PURCHASE'
            FOR UPDATE
            """;

        Map<String, Object> header = one(db, sql, order);


        // Check if already received
        if (header.get("received_at") != null || header.get("cancelled_at") != null) {

            throw new Problem(409, "Already received.");
        }

        long shop = number(header, "shop_id").longValue();


        // Get purchased products
        String productSql = """
            SELECT product_id, quantity, unit_cost, sale_price, purchase_stock_alarm, TO_CHAR(expiry_date,'YYYY-MM-DD') expiry_date
            FROM IMS_ORDER_ITEMS
            WHERE order_id = ?
            ORDER BY product_id
            """;

        var lines = rows(db, productSql, order);
        for (var line : lines) Inventory.lock(db,number(line,"product_id").longValueExact());
        Inventory.lockActiveShop(db,shop);
        for (Map<String, Object> line : lines) {

            long product =
                number(line, "product_id").longValue();

            BigDecimal count = number(line, "quantity");

            var alarm = line.get("purchase_stock_alarm") == null ? null : number(line, "purchase_stock_alarm");
            Inventory.checkCapacity(db, shop, product, count, alarm, "received");
            Batches.receive(db,shop,product,count,number(line,"unit_cost"),
                    header.get("supplier_id"),order,
                    purchaseExpiry((String) line.get("expiry_date")));
            if (line.get("sale_price") != null)
                update(db, "UPDATE IMS_PRODUCT_BATCH SET sale_price=? WHERE purchase_order_id=? AND product_id=? AND shop_id=?",
                    line.get("sale_price"), order, product, shop);
            if (alarm != null)
                update(db, "UPDATE IMS_STOCK SET stock_alarm=? WHERE shop_id=? AND product_id=?", alarm, shop, product);
        }


        // Update order
        String updateSql = """
            UPDATE IMS_ORDERS
            SET received_at = SYSDATE,
                paid = CASE WHEN payment = 'CREDIT' THEN paid ELSE total END
            WHERE id = ?
            """;

        update(db, updateSql, order);

        // Record any missing cash payment after receipt, including trigger-created records.
        if (!"CREDIT".equals(header.get("payment"))) {
            BigDecimal total = number(header, "total");
            BigDecimal recorded = number(one(db, """
                SELECT NVL(SUM(amount), 0) recorded
                FROM IMS_PAYMENT WHERE order_id = ?
                """, order), "recorded");
            BigDecimal missing = total.subtract(recorded);
            if (missing.signum() < 0) {
                throw new Problem(409, "Purchase payment records exceed the total.");
            }
            if (missing.signum() > 0) {
                update(db, """
                    INSERT INTO IMS_PAYMENT (order_id, amount, actor_id)
                    VALUES (?, ?, ?)
                    """, order, missing, user.id());
            }
        }

        return ok();
    }


    // Pay customer credit
    static Object pay(Connection db, User user, String kind,
                      Map<String, String> data) throws SQLException {
        staff(user);

        long order = id(data, "id");

        long customer = customerFilter(user);

        String sql = """
            SELECT total, paid
            FROM IMS_ORDERS
            WHERE kind = ?
            AND id = ?
            AND cancelled_at IS NULL
            AND (kind = 'SALE' OR (payment = 'CREDIT' AND received_at IS NOT NULL))
            AND (? = 0 OR customer_id = ?)
            FOR UPDATE
            """;

        Map<String, Object> header =
            one(db, sql, kind, order, customer, customer);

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
        if (!sale || !user.customer()) staff(user);

        long shop = id(data,"shop_id");
        if (!sale) one(db,"SELECT id FROM IMS_SHOP WHERE id=? AND active=1",shop);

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
                payment = payment.trim().toUpperCase(Locale.ROOT);
            }


            // Check payment type
            if (!payment.equals("CASH") &&
                !payment.equals("CREDIT")) {

                throw new Problem(400, "Select Cash or Credit.");
            }


            // Credit due date
            if (payment.equals("CREDIT")) {

                if (user.customer()) {

                    LocalDate date = LocalDate.now(java.time.ZoneId.of("Asia/Kabul"));
                    date = date.plusDays(7);

                    due = Date.valueOf(date);

                } else {

                    String date = field(data, "due_date");
                    due = parseReviewDate(date, "Due date");
                    if (due.toLocalDate().isBefore(LocalDate.now(java.time.ZoneId.of("Asia/Kabul")))) {
                        throw new Problem(400, "Due date cannot be in the past.");
                    }
                }
            }

        } else {

            // Purchase information
            supplier = id(data, "supplier_id");
            payment = data.getOrDefault("payment", "CASH");
            if (payment == null) throw new Problem(400, "Select Cash or Credit.");
            payment = payment.trim().toUpperCase(Locale.ROOT);
            if (!Set.of("CASH", "CREDIT").contains(payment)) {
                throw new Problem(400, "Select Cash or Credit.");
            }
            if (payment.equals("CREDIT")) {
                due = parseReviewDate(field(data, "due_date"), "Due date");
                if (due.toLocalDate().isBefore(LocalDate.now(java.time.ZoneId.of("Asia/Kabul")))) {
                    throw new Problem(400, "Due date cannot be in the past.");
                }
            }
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
        if (!sale) {
            for (long product : new TreeSet<>(items.keySet())) Inventory.lock(db, product);
            Inventory.lockActiveShop(db, shop);
        }


        // Add products and calculate total
        BigDecimal total = addItems(
            db, items, order, shop, sale
        );

        Inventory.lockActiveShop(db, shop);


        // Calculate discount
        BigDecimal discount = total.multiply(percent);

        discount = discount.movePointLeft(2);

        discount = discount.setScale(2, RoundingMode.HALF_UP);

        total = total.subtract(discount).setScale(2, RoundingMode.HALF_UP);


        // Calculate paid amount
        BigDecimal paid = BigDecimal.ZERO;

        if (sale && "CASH".equals(payment)) {
            paid = total;
        }


        // Update order totals
        String updateSql = """
            UPDATE IMS_ORDERS
            SET total = ?,
                discount = ?,
                paid = ?,
                received_at = NULL
            WHERE id = ?
            """;

        update(db, updateSql,
               total, discount, paid, order);


        if (sale && !user.customer()) complete(db,order);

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

            if (parts.length != requiredParts && (sale || (parts.length != 4 && parts.length != 7))) {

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


    static Date purchaseExpiry(String value) {
        if (value == null || value.isBlank()) return null;
        Date expiry = parseReviewDate(value, "Expiry date");
        if (expiry.toLocalDate().isBefore(LocalDate.now(java.time.ZoneId.of("Asia/Kabul")))) {
            throw new Problem(400, "Expiry date cannot be in the past. Remove or replace the expired item.");
        }
        return expiry;
    }

    // Add products to order
    static BigDecimal addItems(
        Connection db,
        Map<Long, String[]> items,
        long order,
        long shop,
        boolean sale) throws SQLException {

        BigDecimal total = BigDecimal.ZERO;


        for (Long product : items.keySet()) {

            String[] parts = items.get(product);



            // Get product information
            String sql = """
                SELECT price, unit
                FROM IMS_PRODUCT
                WHERE id = ?
                AND active = 1
                FOR UPDATE
                """;

            Map<String, Object> row = one(db, sql, product);

            BigDecimal count = Inventory.productQuantity((String) row.get("unit"), parts[1]);
            BigDecimal unit;
            BigDecimal cost;


            if (sale) {

                // Product locks serialize competing sale requests for the same product.
                checkAvailableStock(db, shop, product, order, count);
                // The current schema uses a global product selling price.
                unit = number(row, "price");

                cost = BigDecimal.ZERO;

            } else {

                unit = money(
                    Map.of("price", parts[2]), "price"
                );

                cost = unit;
            }


            // Insert order product
            String insertSql = """
                INSERT INTO IMS_ORDER_ITEMS
                (order_id, product_id,
                 quantity, unit_price, unit_cost, expiry_date)

                VALUES (?, ?, ?, ?, ?, ?)
                """;

            Date expiry = !sale && parts.length >= 4 ? purchaseExpiry(parts[3]) : null;
            if (!sale) {
                var alarm = parts.length == 7 ? Inventory.stockLimit((String) row.get("unit"), parts[5]) : null;
                Inventory.checkCapacity(db, shop, product, count, alarm, "received");
            }
            update(db, insertSql, order, product, count, unit, cost, expiry);
            if (!sale && parts.length == 7) {
                String productUnit = (String) row.get("unit");
                var salePrice = money(Map.of("price", parts[4]), "price");
                if (salePrice.compareTo(cost) < 0) throw new Problem(400, "Selling price must be at least purchase cost.");
                update(db, """
                    UPDATE IMS_ORDER_ITEMS SET sale_price=?,purchase_stock_alarm=?,units_per_package=?,item_unit=?
                    WHERE order_id=? AND product_id=?
                    """, salePrice, Inventory.stockLimit(productUnit, parts[5]),
                    parts[6].isBlank() ? null : Inventory.productQuantity("kg", parts[6]), productUnit, order, product);
            }


            // Calculate subtotal
            BigDecimal subtotal =
                unit.multiply(count);

            total = total.add(subtotal);
        }

        return total;
    }

    // Pending sales act as logical reservations until completed or cancelled.
    private static void checkAvailableStock(Connection db, long shop, long product,
                                            long order, BigDecimal quantity) throws SQLException {
        BigDecimal available = number(one(db, """
            SELECT NVL((SELECT SUM(quantity) FROM IMS_STOCK
                        WHERE shop_id = ? AND product_id = ?), 0)
                 - NVL((SELECT SUM(l.quantity) FROM IMS_ORDER_ITEMS l
                        JOIN IMS_ORDERS o ON o.id = l.order_id
                        WHERE o.shop_id = ? AND l.product_id = ?
                          AND o.kind = 'SALE' AND o.received_at IS NULL
                          AND o.cancelled_at IS NULL AND o.id <> ?), 0) available
            FROM dual
            """, shop, product, shop, product, order), "available");
        if (quantity.compareTo(available) > 0) {
            throw new Problem(409, "Insufficient available stock for product " + product + ".");
        }
    }

    static Object complete(Connection db,long order) throws SQLException {
        var header = one(db,"""
            SELECT shop_id,received_at,cancelled_at FROM IMS_ORDERS
            WHERE id=? AND kind='SALE' FOR UPDATE
            """,order);
        if (header.get("received_at") != null || header.get("cancelled_at") != null)
            throw new Problem(409,"Only pending sales can be completed.");
        long shop = number(header,"shop_id").longValueExact();
        var lines = rows(db,"SELECT product_id,quantity FROM IMS_ORDER_ITEMS WHERE order_id=? ORDER BY product_id",order);
        for (var line : lines) Inventory.lock(db,number(line,"product_id").longValueExact());
        Inventory.lockActiveShop(db,shop);
        for (var line : lines) {
            long product = number(line,"product_id").longValueExact();
            BigDecimal quantity = number(line,"quantity");
            checkAvailableStock(db, shop, product, order, quantity);
            var allocations = Batches.take(db,shop,product,quantity,true);
            for (var allocation : allocations) {
                update(db,"INSERT INTO IMS_SALES_BATCH(order_id,product_id,batch_id,quantity,unit_cost) VALUES(?,?,?,?,?)",
                        order,product,allocation.id(),allocation.quantity(),allocation.cost());
            }
            var average = Batches.cost(allocations).divide(quantity,2,RoundingMode.HALF_UP);
            update(db,"UPDATE IMS_ORDER_ITEMS SET unit_cost=? WHERE order_id=? AND product_id=?",average,order,product);
        }
        update(db,"UPDATE IMS_ORDERS SET received_at=SYSDATE WHERE id=?",order);
        return ok();
    }
}