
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

        if (kind.equals("SALE") && action.equals("review-prices") && user.customer()) {
            return reviewPrices(db, user, data);
        }


        if (kind.equals("SALE") && user.customer()
            && Set.of("quote-cart", "checkout").contains(action)) {
            return customerCheckout(db, user, data, action.equals("checkout"));
        }

        if (kind.equals("SALE") && action.equals("quote")) {
            long shop = id(data, "shop_id");
            checkShop(db, shop);
            BigDecimal total = BigDecimal.ZERO;
            List<Map<String, Object>> products = new ArrayList<>();
            for (var entry : getItems(data, true).entrySet()) {
                long product = entry.getKey();
                BigDecimal count = Inventory.productQuantity(db, product, entry.getValue()[1]);
                var allocations = Batches.quote(db, shop, product, count);
                var subtotal = Batches.saleTotal(allocations);
                total = total.add(subtotal);
                products.add(Map.of("product_id", product, "subtotal", subtotal,
                    "prices", priceBreakdown(allocations), "quote", quoteKey(allocations)));
            }
            return Map.of("subtotal", total, "products", products);
        }

        if (action.equals("add")) {
            return kind.equals("SALE") ? createSale(db,user,data,Map.of()) : create(db,user,kind,data);
        }

        if (kind.equals("PURCHASE") && action.equals("add-product-lines")) {
            return createPurchase(db,user,data);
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
            return editSaleDueDate(db, data);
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
                AND paid = 0
                """, id(data,"id"), kind);
            if (changed != 1) throw new Problem(409,kind.equals("SALE") ? "Only pending sales without payments can be cancelled." : "Only pending purchase orders without payments can be cancelled.");
            return ok();
        }

        return unknown();
    }


    private static Object editSaleDueDate(Connection db, Map<String, String> data) throws SQLException {
        long order = id(data, "id");
        Date due = formDate(data, "due_date");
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

    static void installPurchaseSchema(Connection db) throws SQLException {
        for (String ddl : List.of(
            "ALTER TABLE IMS_ORDERS ADD (PURCHASE_REQUEST_ID VARCHAR2(36))",
            "ALTER TABLE IMS_ORDER_ITEMS ADD (PURCHASE_STOCK_ALARM NUMBER(10))",
            "ALTER TABLE IMS_ORDER_ITEMS ADD (UNITS_PER_PACKAGE NUMBER(15,3))",
            "CREATE UNIQUE INDEX IMS_ORDER_PURCHASE_REQUEST_UQ ON IMS_ORDERS(PURCHASE_REQUEST_ID)")) {
            installDdl(db,ddl);
        }
    }

    static void installDdl(Connection db,String ddl) throws SQLException {
        try (Statement statement = db.createStatement()) {
            statement.execute(ddl);
        } catch (SQLException error) {
            int existing = ddl.startsWith("ALTER TABLE") ? 1430 : 955;
            if (error.getErrorCode() != existing) throw error;
        }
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
                        staff(user);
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
            return create(db,user,"PURCHASE",order,token,null,Map.of());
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
                   CASE WHEN o.pooled_sale=1 THEN COALESCE((
                       SELECT CASE WHEN COUNT(DISTINCT lot.shop_id)>1 THEN 'Multiple shops' ELSE MIN(location.name) END
                       FROM IMS_SALES_BATCH a JOIN IMS_PRODUCT_BATCH lot ON lot.id=a.batch_id
                       JOIN IMS_SHOP location ON location.id=lot.shop_id WHERE a.order_id=o.id
                   ),h.name) ELSE h.name END shop,
                   c.name customer,
                   v.name supplier,
                   a.name recorded_by,
                   o.created_at,
                   o.received_at,
                   o.cancelled_at,
                   CASE WHEN o.cancelled_at IS NOT NULL THEN 'CANCELLED'
                        WHEN o.received_at IS NULL THEN 'PENDING'
                        WHEN o.kind='PURCHASE' THEN 'RECEIVED' ELSE 'COMPLETED' END status,
                   o.total + o.discount subtotal,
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

        var orders = rows(db, sql, kind, customer, user.id());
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
                   CASE WHEN o.pooled_sale=1 THEN COALESCE((
                       SELECT CASE WHEN COUNT(DISTINCT lot.shop_id)>1 THEN 'Multiple shops' ELSE MIN(location.name) END
                       FROM IMS_SALES_BATCH a JOIN IMS_PRODUCT_BATCH lot ON lot.id=a.batch_id
                       JOIN IMS_SHOP location ON location.id=lot.shop_id WHERE a.order_id=o.id
                   ),h.name) ELSE h.name END shop,
                   c.name customer,
                   v.name supplier,
                   o.total + o.discount subtotal,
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

        Object header = one(db, sql,
                            order, kind, customer, user.id());


        // Get products
        String productSql = """
            SELECT p.name,l.quantity,COALESCE(l.item_unit,p.unit) unit,l.unit_cost purchase_price,ROUND(l.quantity*l.unit_cost,2) subtotal,
                   l.sale_price,l.expiry_date,l.units_per_package,l.purchase_stock_alarm low_stock_alert
            FROM IMS_ORDER_ITEMS l JOIN IMS_PRODUCT p ON p.id=l.product_id
            WHERE l.order_id = ?
            ORDER BY p.name
            """;

        Object products = kind.equals("SALE") ? rows(db, """
            SELECT name,SUM(quantity) quantity,unit,unit_price,SUM(subtotal) subtotal
            FROM (
                SELECT p.id,p.name,SUM(a.quantity) quantity,COALESCE(l.item_unit,p.unit) unit,a.sale_price unit_price,
                       ROUND(SUM(a.quantity)*a.sale_price,2) subtotal
                FROM IMS_SALES_BATCH a JOIN IMS_PRODUCT p ON p.id=a.product_id
                JOIN IMS_PRODUCT_BATCH lot ON lot.id=a.batch_id
                JOIN IMS_ORDER_ITEMS l ON l.order_id=a.order_id AND l.product_id=a.product_id
                WHERE a.order_id=? AND a.sale_price IS NOT NULL
                GROUP BY p.id,p.name,COALESCE(l.item_unit,p.unit),a.sale_price,lot.shop_id
            )
            GROUP BY id,name,unit,unit_price
            UNION ALL
            SELECT p.name,l.quantity,COALESCE(l.item_unit,p.unit) unit,l.unit_price,
                   COALESCE(l.fifo_total,ROUND(l.quantity*l.unit_price,2)) subtotal
            FROM IMS_ORDER_ITEMS l JOIN IMS_PRODUCT p ON p.id=l.product_id
            WHERE l.order_id=? AND NOT EXISTS (
                SELECT 1 FROM IMS_SALES_BATCH a WHERE a.order_id=l.order_id AND a.product_id=l.product_id
                AND a.sale_price IS NOT NULL
            )
            ORDER BY name,unit_price
            """, order, order) : rows(db, productSql, order);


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
        if (kind.equals("SALE")) {
            result.put("fulfillment",rows(db,"""
                SELECT s.name shop,p.name product,SUM(a.quantity) quantity,p.unit,a.sale_price unit_price
                FROM IMS_SALES_BATCH a JOIN IMS_PRODUCT_BATCH lot ON lot.id=a.batch_id
                JOIN IMS_SHOP s ON s.id=lot.shop_id JOIN IMS_PRODUCT p ON p.id=a.product_id
                WHERE a.order_id=? AND a.sale_price IS NOT NULL
                GROUP BY s.id,s.name,p.id,p.name,p.unit,a.sale_price
                ORDER BY s.name,p.name,a.sale_price
                """,order));
        }
        if (kind.equals("SALE") && !user.customer()) {
            result.put("batch_allocations",rows(db,"""
                SELECT b.batch_id,b.product_id,p.name product,b.quantity,p.unit,b.unit_cost,b.sale_price,
                       h.name shop,v.name supplier,
                       b.quantity - NVL((SELECT SUM(r.quantity) FROM IMS_SALE_RETURN r
                          WHERE r.order_id=b.order_id AND r.product_id=b.product_id
                            AND r.batch_id=b.batch_id),0) returnable_quantity
                FROM IMS_SALES_BATCH b JOIN IMS_PRODUCT p ON p.id=b.product_id
                JOIN IMS_PRODUCT_BATCH lot ON lot.id=b.batch_id
                JOIN IMS_SHOP h ON h.id=lot.shop_id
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

            Inventory.checkCapacity(db,shop,product,count,
                line.get("purchase_stock_alarm")==null ? null : number(line,"purchase_stock_alarm"),"received");
            Batches.receive(db,shop,product,count,number(line,"unit_cost"),
                    header.get("supplier_id"),order,
                    purchaseExpiry((String) line.get("expiry_date")), line.get("sale_price") == null
                        ? number(one(db, "SELECT GREATEST(price,?) price FROM IMS_PRODUCT WHERE id=?", line.get("unit_cost"), product), "price")
                        : number(line, "sale_price"));
            if (line.get("purchase_stock_alarm") != null) {
                update(db,"UPDATE IMS_STOCK SET stock_alarm=? WHERE shop_id=? AND product_id=?",
                    line.get("purchase_stock_alarm"),shop,product);
            }
        }


        BigDecimal settlement = "CREDIT".equals(header.get("payment")) ? BigDecimal.ZERO
            : number(header,"total").subtract(number(header,"paid"));
        if (settlement.signum() > 0) recordPayment(db,order,settlement,user.id());
        update(db,"UPDATE IMS_ORDERS SET received_at=SYSDATE,paid=paid+? WHERE id=?",settlement,order);

        return ok();
    }


    // Pay customer credit
    static Object pay(Connection db, User user, String kind,
                      Map<String, String> data)
                      throws SQLException {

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
            one(db, sql, kind, order, customer, user.id());

        String request=Integrity.requestId(data);
        if (Integrity.alreadyRecorded(db,Integrity.Entry.PAYMENT,user.id(),request)) return ok();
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


        update(db,"INSERT INTO IMS_PAYMENT(order_id,amount,actor_id,request_id) VALUES(?,?,?,?)",order,amount,user.id(),request);

        return ok();
    }


    static BigDecimal purchasePayment(String method,BigDecimal amount,BigDecimal total) {
        if (amount.signum()<0 || amount.compareTo(total)>0)
            throw new Problem(400,"Paid amount must be between zero and the purchase total.");
        if ("CASH".equals(method) && amount.signum()>0 && amount.compareTo(total)!=0)
            throw new Problem(400,"Enter the full total for cash, or choose credit for a partial payment.");
        return amount;
    }

    private static void recordPayment(Connection db,long order,BigDecimal amount,long actor) throws SQLException {
        update(db,"INSERT INTO IMS_PAYMENT(order_id,amount,actor_id) VALUES(?,?,?)",order,amount,actor);
    }

    // Create new sale or purchase
    static Map<String,Object> create(Connection db, User user,
                         String kind, Map<String, String> data)
                         throws SQLException {
        return create(db,user,kind,data,null,null,Map.of());
    }

    private static Map<String,Object> create(Connection db,User user,String kind,
                                             Map<String,String> data,String purchaseRequest,String saleRequest,
                                             Map<Long,List<Batches.Allocation>> pooled) throws SQLException {

        boolean sale = kind.equals("SALE");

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
                one(db,"SELECT id FROM IMS_ACCOUNT WHERE id=? AND role='CUSTOMER' AND active=1",customer);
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

                    due = Date.valueOf(LocalDate.now(java.time.ZoneId.of("Asia/Kabul")).plusDays(7));

                } else {

                    due = formDate(data,"due_date");
                    if (due.toLocalDate().isBefore(LocalDate.now(java.time.ZoneId.of("Asia/Kabul")))) {
                        throw new Problem(400, "Due date cannot be in the past.");
                    }
                }
            }

        } else {

            // Purchase information
            supplier = id(data, "supplier_id");
            payment = data.getOrDefault("payment", "CASH").trim().toUpperCase(Locale.ROOT);
            if (!Set.of("CASH", "CREDIT").contains(payment)) {
                throw new Problem(400, "Select Cash or Credit.");
            }
            if (payment.equals("CREDIT")) {
                due = formDate(data,"due_date");
                if (due.toLocalDate().isBefore(LocalDate.now(java.time.ZoneId.of("Asia/Kabul")))) {
                    throw new Problem(400, "Due date cannot be in the past.");
                }
            }
        }


        // Create order
        String sql = """
            INSERT INTO IMS_ORDERS
            (kind, shop_id, supplier_id,
             customer_id, actor_id, payment, due_date, purchase_request_id, sale_request_id, pooled_sale)

            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

        long order = insert(db, sql,
                            kind, shop, supplier,
                            customer, user.id(),
                            payment, due, purchaseRequest, saleRequest, pooled.isEmpty() ? null : 1);


        // Get order products
        Map<Long, String[]> items = getItems(data, sale);
        if (!sale) {
            for (long product : items.keySet()) Inventory.lock(db,product);
            Inventory.lockActiveShop(db,shop);
        }

        // Add products and calculate total
        BigDecimal total = addItems(
            db, items, order, shop, sale, user.customer(), data, pooled
        );

        Inventory.lockActiveShop(db, shop);


        if (sale && data.containsKey("expected_subtotal")
            && total.compareTo(decimal(field(data,"expected_subtotal"),"quoted subtotal")) != 0)
            throw new Problem(409, "FIFO pricing changed. Reopen the cart to review the current subtotal.");

        // Calculate discount
        BigDecimal discount = calculateDiscount(total,percent);

        total = total.subtract(discount).setScale(2, RoundingMode.HALF_UP);
        if (!pooled.isEmpty() && total.compareTo(decimal(field(data,"expected_payable"),"quoted payable amount")) != 0)
            throw new Problem(409,"The payable amount changed. Review and confirm the cart again.");


        // Calculate paid amount
        BigDecimal paid = BigDecimal.ZERO;

        if (sale && "CASH".equals(payment)) {
            if (!data.getOrDefault("paid_amount","").isBlank()) purchasePayment(payment,money(data,"paid_amount"),total);
            paid = total;
        } else if (!data.getOrDefault("paid_amount","").isBlank() && (!sale || !user.customer())) {
            paid = purchasePayment(payment,money(data,"paid_amount"),total);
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

        if (paid.signum() > 0) recordPayment(db,order,paid,user.id());


        // Return result
        Map<String, Object> result = new LinkedHashMap<>();

        result.put("id", order);
        result.put("total", total);
        result.put("discount", discount);
        result.put("paid", paid);
        result.put("balance", total.subtract(paid));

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

            if (parts.length != requiredParts && (sale || (parts.length != 4 && parts.length != 5 && parts.length != 7))) {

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
        Date expiry = formDate(Map.of("expiry_date",value),"expiry_date");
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
        boolean sale,
        boolean customer, Map<String, String> data, Map<Long,List<Batches.Allocation>> pooled) throws SQLException {

        BigDecimal total = BigDecimal.ZERO;


        for (Long product : items.keySet()) {

            String[] parts = items.get(product);



            // Get product information
            String sql = """
                SELECT price, supplier_id, unit
                FROM IMS_PRODUCT
                WHERE id = ?
                AND active = 1
                FOR UPDATE
                """;

            Map<String, Object> row = one(db, sql, product);

            BigDecimal count = Inventory.productQuantity((String) row.get("unit"), parts[1]);
            BigDecimal unit;
            BigDecimal cost;
            BigDecimal salePrice = null;
            BigDecimal subtotal;
            String fifoQuote = null;
            List<Batches.Allocation> allocations = List.of();

            if (sale) {

                allocations = pooled.isEmpty() ? Batches.quote(db,shop,product,count) : pooled.get(product);
                fifoQuote = quoteKey(allocations);
                if (customer && pooled.isEmpty() && !fifoQuote.equals(data.get("quote_" + product)))
                    throw new Problem(409, "FIFO prices or quantities changed. Review and confirm the cart again.");
                subtotal = Batches.saleTotal(allocations);
                unit = subtotal.divide(count, 2, RoundingMode.HALF_UP);

                cost = BigDecimal.ZERO;

            } else {

                unit = money(
                    Map.of("price", parts[2]), "price"
                );

                cost = unit;
                subtotal = unit.multiply(count).setScale(2,RoundingMode.HALF_UP);
                if (parts.length >= 5 && !parts[4].isBlank()) {
                    salePrice = money(Map.of("price", parts[4]), "price");
                    if (salePrice.compareTo(cost) < 0)
                        throw new Problem(400, "Selling price must be at least the purchase cost.");
                }
            }


            // Insert order product
            String insertSql = """
                INSERT INTO IMS_ORDER_ITEMS
                (order_id, product_id,
                 quantity, unit_price, unit_cost, expiry_date, sale_price, fifo_total, fifo_quote,
                 purchase_stock_alarm, units_per_package, item_unit)

                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;

            Date expiry = !sale && parts.length >= 4 ? purchaseExpiry(parts[3]) : null;
            BigDecimal alarm = !sale && parts.length == 7 ? Inventory.stockLimit((String)row.get("unit"),parts[5]) : null;
            BigDecimal packageSize = !sale && parts.length == 7 && !parts[6].isBlank()
                ? Inventory.productQuantity("kg",parts[6]) : null;
            if (!sale) Inventory.checkCapacity(db,shop,product,count,alarm,"ordered");
            update(db, insertSql, order, product, count, unit, cost, expiry, salePrice,
                sale ? subtotal : null, fifoQuote, alarm, packageSize, row.get("unit"));
            if (sale) saveBatchLines(db,order,product,allocations);


            // Calculate subtotal

            total = total.add(subtotal);
        }

        return total;
    }

    private static void saveBatchLines(Connection db,long order,long product,List<Batches.Allocation> allocations)
            throws SQLException {
        update(db,"DELETE FROM IMS_SALES_BATCH WHERE order_id=? AND product_id=?",order,product);
        for (var allocation : allocations) {
            update(db,"""
                INSERT INTO IMS_SALES_BATCH(order_id,product_id,batch_id,quantity,unit_cost,sale_price)
                VALUES(?,?,?,?,?,?)
                """,order,product,allocation.id(),allocation.quantity(),allocation.cost(),allocation.price());
        }
    }

    private static Map<String,Object> findSaleRequest(Connection db,User user,String request) throws SQLException {
        if (request == null) return null;
        var existing = rows(db,"SELECT id,total,paid FROM IMS_ORDERS WHERE kind='SALE' AND actor_id=? AND sale_request_id=?",
            user.id(),request);
        return existing.isEmpty() ? null : existing.get(0);
    }

    private static String saleRequest(Map<String,String> data) {
        return data.containsKey("request_id") ? UUID.fromString(field(data,"request_id")).toString() : null;
    }

    private static Map<String,Object> createSale(Connection db,User user,Map<String,String> data,
                                                Map<Long,List<Batches.Allocation>> pooled) throws SQLException {
        String request = saleRequest(data);
        var existing = findSaleRequest(db,user,request);
        if (existing != null) return existing;
        var save = db.setSavepoint();
        try {
            return create(db,user,"SALE",data,null,request,pooled);
        } catch (SQLException error) {
            if (request == null || error.getErrorCode()!=1) throw error;
            db.rollback(save);
            existing = findSaleRequest(db,user,request);
            if (existing == null) throw error;
            return existing;
        }
    }

    private static Object customerCheckout(Connection db,User user,Map<String,String> data,boolean checkout)
            throws SQLException {
        if (checkout) {
            var existing = findSaleRequest(db,user,saleRequest(data));
            if (existing != null) return existing;
        }
        var items = getItems(data,true);
        Map<Long,List<Batches.Allocation>> pooled = new TreeMap<>();
        List<Map<String,Object>> products = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        for (var item : items.entrySet()) {
            long product = item.getKey();
            var quantity = Inventory.productQuantity(db,product,item.getValue()[1]);
            var allocations = Batches.quoteAcrossShops(db,product,quantity);
            String quote = checkoutKey(allocations);
            if (checkout && !quote.equals(data.get("quote_" + product)))
                throw new Problem(409,"Stock or pricing changed. Reopen the cart to review the updated prices.");
            pooled.put(product,allocations);
            BigDecimal amount = Batches.saleTotal(allocations);
            subtotal = subtotal.add(amount);
            products.add(Map.of("product_id",product,"subtotal",amount,
                "prices",priceBreakdown(allocations),"quote",quote));
        }
        BigDecimal percent = getDiscount(db,user.id());
        BigDecimal discount = calculateDiscount(subtotal,percent);
        BigDecimal payable = subtotal.subtract(discount);
        if (!checkout) return Map.of("products",products,"subtotal",subtotal,"discount",discount,"payable",payable);
        if (payable.compareTo(decimal(field(data,"expected_payable"),"quoted payable amount")) != 0)
            throw new Problem(409,"The payable amount changed. Review and confirm the cart again.");

        var locations = new TreeSet<Long>();
        for (var plan : pooled.values()) for (var batch : plan) locations.add(batch.shopId());
        for (long location : locations) Inventory.lockActiveShop(db,location);
        Map<String,String> order = new HashMap<>(data);
        long anchor = pooled.values().iterator().next().get(0).shopId();
        order.put("shop_id",Long.toString(anchor));
        return createSale(db,user,order,pooled);
    }

    private static String checkoutKey(List<Batches.Allocation> allocations) {
        StringBuilder plan = new StringBuilder();
        for (var batch : allocations) {
            plan.append(batch.id()).append(':').append(batch.shopId()).append(':')
                .append(batch.quantity().stripTrailingZeros().toPlainString()).append('@')
                .append(batch.price().stripTrailingZeros().toPlainString()).append(';');
        }
        return UUID.nameUUIDFromBytes(plan.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }

    private static Object reviewPrices(Connection db, User user, Map<String, String> data) throws SQLException {
        long order = id(data, "id");
        var header = one(db, """
            SELECT shop_id,paid,NVL(pooled_sale,0) pooled_sale FROM IMS_ORDERS
            WHERE id=? AND kind='SALE' AND customer_id=?
            AND received_at IS NULL AND cancelled_at IS NULL FOR UPDATE
            """, order, user.id());
        long shop = number(header, "shop_id").longValueExact();
        boolean accept = "1".equals(data.get("accept"));
        var items = rows(db, "SELECT i.product_id,i.quantity,p.name product FROM IMS_ORDER_ITEMS i JOIN IMS_PRODUCT p ON p.id=i.product_id WHERE i.order_id=? ORDER BY i.product_id", order);
        List<Map<String,Object>> products = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        for (var item : items) {
            long product = number(item, "product_id").longValueExact();
            BigDecimal quantity = number(item, "quantity");
            var allocations = number(header,"pooled_sale").intValue() == 1
                ? Batches.quoteAcrossShops(db,product,quantity) : Batches.quote(db,shop,product,quantity);
            String quote = quoteKey(allocations);
            BigDecimal amount = Batches.saleTotal(allocations);
            subtotal = subtotal.add(amount);
            String reviewQuote = checkoutKey(allocations);
            products.add(Map.of("product_id", product, "product", item.get("product"), "prices", priceBreakdown(allocations), "quote", reviewQuote));
            if (accept) {
                if (!reviewQuote.equals(data.get("quote_" + product)))
                    throw new Problem(409, "Stock or prices changed again. Review the order prices before confirming.");
                update(db, """
                    UPDATE IMS_ORDER_ITEMS SET unit_price=?,fifo_total=?,fifo_quote=?
                    WHERE order_id=? AND product_id=?
                    """, amount.divide(quantity,2,RoundingMode.HALF_UP), amount, quote, order, product);
                saveBatchLines(db,order,product,allocations);
            }
        }
        BigDecimal discount = calculateDiscount(subtotal,getDiscount(db,user.id()));
        BigDecimal total = subtotal.subtract(discount);
        if (accept) {
            if (total.compareTo(decimal(field(data,"expected_total"),"quoted total")) != 0)
                throw new Problem(409, "The order total changed. Review the order prices before confirming.");
            if (total.compareTo(number(header,"paid")) < 0)
                throw new Problem(409, "The new total is below the amount already paid. Contact an administrator.");
            update(db,"UPDATE IMS_ORDERS SET total=?,discount=? WHERE id=?",total,discount,order);
        }
        return Map.of("products",products,"subtotal",subtotal,"discount",discount,"total",total);
    }


    private static BigDecimal calculateDiscount(BigDecimal subtotal,BigDecimal percent) {
        return subtotal.multiply(percent).movePointLeft(2).setScale(2,RoundingMode.HALF_UP);
    }

    private static List<Map<String, Object>> priceBreakdown(List<Batches.Allocation> allocations) {
        return Batches.priceGroups(allocations).entrySet().stream().map(entry -> Map.<String,Object>of(
            "unit_price", entry.getKey(), "quantity", entry.getValue().quantity(),
            "subtotal", entry.getValue().subtotal())).toList();
    }

    private static String quoteKey(List<Batches.Allocation> allocations) {
        StringBuilder prices = new StringBuilder();
        for (var line : priceBreakdown(allocations)) {
            prices.append(((BigDecimal) line.get("quantity")).stripTrailingZeros().toPlainString())
                .append('@').append(((BigDecimal) line.get("unit_price")).toPlainString()).append(';');
        }
        return UUID.nameUUIDFromBytes(prices.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }

    private static boolean matchesPlan(List<Map<String,Object>> planned,List<Batches.Allocation> actual) {
        if (planned.size() != actual.size()) return false;
        var ordered = actual.stream().sorted(Comparator.comparingLong(Batches.Allocation::id)).toList();
        for (int index = 0; index < planned.size(); index++) {
            var expected = planned.get(index);
            var batch = ordered.get(index);
            if (number(expected,"batch_id").longValueExact() != batch.id()
                || number(expected,"quantity").compareTo(batch.quantity()) != 0
                || number(expected,"sale_price").compareTo(batch.price()) != 0) return false;
        }
        return true;
    }

    static Object complete(Connection db,long order) throws SQLException {
        var header = one(db,"""
            SELECT shop_id,received_at,cancelled_at,NVL(pooled_sale,0) pooled_sale FROM IMS_ORDERS
            WHERE id=? AND kind='SALE' FOR UPDATE
            """,order);
        if (header.get("received_at") != null || header.get("cancelled_at") != null)
            throw new Problem(409,"Only pending sales can be completed.");
        long shop = number(header,"shop_id").longValueExact();
        var lines = rows(db,"SELECT product_id,quantity,fifo_total,fifo_quote FROM IMS_ORDER_ITEMS WHERE order_id=? ORDER BY product_id",order);
        for (var line : lines) Inventory.lock(db,number(line,"product_id").longValueExact());
        boolean pooled = number(header,"pooled_sale").intValue() == 1;
        Set<Long> shops = new TreeSet<>();
        Map<Long,List<Batches.Allocation>> plans = new TreeMap<>();
        if (!pooled) shops.add(shop);
        for (var line : lines) {
            long product = number(line,"product_id").longValueExact();
            BigDecimal quantity = number(line,"quantity");
            var allocations = pooled ? Batches.quoteAcrossShops(db,product,quantity) : Batches.quote(db,shop,product,quantity);
            plans.put(product,allocations);
            for (var batch : allocations) shops.add(batch.shopId());
            var planned = rows(db,"""
                SELECT batch_id,quantity,sale_price FROM IMS_SALES_BATCH
                WHERE order_id=? AND product_id=? AND sale_price IS NOT NULL ORDER BY batch_id
                """,order,product);
            if ((!planned.isEmpty() && !matchesPlan(planned,allocations))
                || (line.get("fifo_quote") != null && !quoteKey(allocations).equals(line.get("fifo_quote")))
                || (line.get("fifo_total") != null && Batches.saleTotal(allocations).compareTo(number(line,"fifo_total")) != 0))
                throw new Problem(409,"FIFO prices changed. Ask the customer to review and confirm the current order prices.");
        }
        for (long location : shops) Inventory.lockActiveShop(db,location);
        for (var entry : plans.entrySet()) {
            long product = entry.getKey();
            var allocations = entry.getValue();
            Map<Long,BigDecimal> quantities = new TreeMap<>();
            for (var batch : allocations) quantities.merge(batch.shopId(),batch.quantity(),BigDecimal::add);
            for (var location : quantities.entrySet()) Batches.take(db,location.getKey(),product,location.getValue(),true);
            saveBatchLines(db,order,product,allocations);
            BigDecimal quantity = quantities.values().stream().reduce(BigDecimal.ZERO,BigDecimal::add);
            var average = Batches.cost(allocations).divide(quantity,2,RoundingMode.HALF_UP);
            update(db,"UPDATE IMS_ORDER_ITEMS SET unit_cost=? WHERE order_id=? AND product_id=?",average,order,product);
        }
        update(db,"UPDATE IMS_ORDERS SET received_at=SYSDATE WHERE id=?",order);
        return ok();
    }
}
