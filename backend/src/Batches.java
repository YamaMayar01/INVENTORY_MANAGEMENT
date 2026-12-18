package com.inventory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static com.inventory.Server.*;

class Batches {
    static final String FIFO_ORDER = "arrived_at NULLS FIRST,id";

    record Allocation(long id, BigDecimal quantity, BigDecimal cost, BigDecimal price, long shopId, Object supplier,
                      Object purchase, Object receivedAt, Object expiry) {}

    static void installPricing(Connection db) throws SQLException {
        addPriceColumn(db, "IMS_PRODUCT_BATCH", "SALE_PRICE", "NUMBER(12,2)");
        addPriceColumn(db, "IMS_ORDER_ITEMS", "SALE_PRICE", "NUMBER(12,2)");
        addPriceColumn(db, "IMS_ORDER_ITEMS", "FIFO_TOTAL", "NUMBER(16,2)");
        addPriceColumn(db, "IMS_ORDER_ITEMS", "FIFO_QUOTE", "VARCHAR2(36)");
        addPriceColumn(db, "IMS_SALES_BATCH", "SALE_PRICE", "NUMBER(12,2)");
    }

    private static void addPriceColumn(Connection db, String table, String column, String type) throws SQLException {
        try (Statement statement = db.createStatement()) {
            statement.execute("ALTER TABLE " + table + " ADD (" + column + " " + type + ")");
        } catch (SQLException error) {
            if (error.getErrorCode() != 1430) throw error;
        }
    }

    static Object run(Connection db, User user, String action, Map<String,String> data) throws SQLException {
        staff(user);
        if (action.equals("sale-price")) {
            admin(user);
            long batch=id(data,"id");
            var price=money(data,"sale_price");
            long product=number(one(db,"SELECT product_id FROM IMS_PRODUCT_BATCH WHERE id=?",batch),"product_id").longValueExact();
            Inventory.lock(db,product);
            var current=one(db,"SELECT unit_cost,sale_price,quantity FROM IMS_PRODUCT_BATCH WHERE id=? FOR UPDATE",batch);
            if (number(current,"quantity").signum()==0) throw new Problem(409,"The batch has no remaining stock.");
            if (price.compareTo(number(current,"unit_cost"))<0)
                throw new Problem(400,"Selling price must be at least the batch purchase cost.");
            if (current.get("sale_price")==null || price.compareTo(number(current,"sale_price"))!=0) {
                update(db,"UPDATE IMS_PRODUCT_BATCH SET sale_price=? WHERE id=?",price,batch);
                update(db,"INSERT INTO IMS_LOG(actor_id,action,details) VALUES(?,?,?)",user.id(),"Batch sale price",
                    "Batch #" + batch + ": " + current.get("sale_price") + " AFN -> " + price.toPlainString() + " AFN");
            }
            return ok();
        }
        if (!action.equals("list")) return unknown();
        if ("1".equals(data.get("warehouse_active"))) {
            return rows(db, """
                SELECT b.id batch_id,v.name supplier,
                       b.unit_cost purchase_price,b.sale_price,
                       b.quantity,b.expiry_date,'Active' status
                FROM IMS_PRODUCT_BATCH b
                JOIN IMS_SHOP s ON s.id=b.shop_id AND s.active=1 AND s.warehouse=1
                JOIN IMS_PRODUCT p ON p.id=b.product_id AND p.active=1
                LEFT JOIN IMS_SUPPLIER v ON v.id=b.supplier_id
                WHERE b.product_id=? AND b.shop_id=? AND b.quantity>0
                ORDER BY b.arrived_at NULLS FIRST,b.id
                FETCH FIRST 1 ROW ONLY
                """, id(data,"product_id"), id(data,"shop_id"));
        }
        long product = data.containsKey("product_id") ? id(data, "product_id") : 0;
        long shop = data.containsKey("shop_id") ? id(data, "shop_id") : 0;
        return rows(db, """
            SELECT b.id batch_id,p.name product,p.unit,s.name shop,v.name supplier,b.purchase_order_id,
                   b.received_at,b.expiry_date,b.unit_cost,b.sale_price,b.received_quantity,b.quantity,
                   b.shop_id,s.warehouse,b.arrived_at,
                   CASE WHEN b.sale_price IS NOT NULL AND (b.expiry_date IS NULL OR b.expiry_date >= TRUNC(SYSDATE))
                        THEN 1 ELSE 0 END sale_eligible
            FROM IMS_PRODUCT_BATCH b JOIN IMS_PRODUCT p ON p.id=b.product_id
            JOIN IMS_SHOP s ON s.id=b.shop_id LEFT JOIN IMS_SUPPLIER v ON v.id=b.supplier_id
            WHERE (? = 0 OR b.product_id = ?) AND (? = 0 OR b.shop_id = ?)
            ORDER BY b.arrived_at NULLS FIRST,b.id
            """, product, product, shop, shop);
    }

    static void receive(Connection db,long shop,long product,BigDecimal quantity,BigDecimal cost,
                        Object supplier,Object order,Object expiry,BigDecimal price) throws SQLException {
        synchronize(db,shop,product);
        Inventory.add(db,shop,product,quantity);
        update(db, "UPDATE IMS_PRODUCT SET cost=? WHERE id=?", cost, product);
        update(db,"""
            INSERT INTO IMS_PRODUCT_BATCH(shop_id,product_id,supplier_id,purchase_order_id,
                         unit_cost,received_quantity,quantity,expiry_date,sale_price,arrived_at)
            VALUES(?,?,?,?,?,?,?,?,?,SYSTIMESTAMP)
            """,shop,product,supplier,order,cost,quantity,quantity,expiry,price);
    }

    // Require recorded batch provenance before moving or pricing stock.
    static void synchronize(Connection db,long shop,long product) throws SQLException {
        Inventory.lock(db,product);
        var current = one(db,"""
            SELECT NVL((SELECT quantity FROM IMS_STOCK WHERE shop_id=? AND product_id=?),0) stock,
                   NVL((SELECT SUM(quantity) FROM IMS_PRODUCT_BATCH WHERE shop_id=? AND product_id=?),0) batches
            FROM dual
            """,shop,product,shop,product);
        if (number(current,"stock").compareTo(number(current,"batches"))!=0)
            throw new Problem(409,"Stock and batch quantities differ. Reconcile this product and location before continuing.");
    }


    static List<Allocation> take(Connection db,long shop,long product,BigDecimal quantity,boolean sale) throws SQLException {
        synchronize(db,shop,product);
        Inventory.remove(db,shop,product,quantity);
        return allocate(db,shop,product,quantity,sale,true);
    }

    static List<Allocation> quote(Connection db,long shop,long product,BigDecimal quantity) throws SQLException {
        synchronize(db,shop,product);
        return allocate(db,shop,product,quantity,true,false);
    }

    static List<Allocation> quoteAcrossShops(Connection db,long product,BigDecimal quantity) throws SQLException {
        Inventory.lock(db,product);
        return allocate(db,0,product,quantity,true,false);
    }

    record PriceGroup(BigDecimal quantity, BigDecimal subtotal) {}

    static Map<BigDecimal,PriceGroup> priceGroups(List<Allocation> allocations) {
        Map<BigDecimal,Map<Long,BigDecimal>> quantities = new LinkedHashMap<>();
        for (var allocation : allocations) {
            quantities.computeIfAbsent(allocation.price().stripTrailingZeros(), key -> new LinkedHashMap<>())
                .merge(allocation.shopId(),allocation.quantity(),BigDecimal::add);
        }
        Map<BigDecimal,PriceGroup> groups = new LinkedHashMap<>();
        for (var entry : quantities.entrySet()) {
            var price = entry.getKey();
            var quantity = BigDecimal.ZERO;
            var subtotal = BigDecimal.ZERO;
            for (var shopQuantity : entry.getValue().values()) {
                quantity = quantity.add(shopQuantity);
                subtotal = subtotal.add(price.multiply(shopQuantity).setScale(2, java.math.RoundingMode.HALF_UP));
            }
            groups.put(price,new PriceGroup(quantity,subtotal));
        }
        return groups;
    }

    static BigDecimal saleTotal(List<Allocation> allocations) {
        return priceGroups(allocations).values().stream().map(PriceGroup::subtotal)
            .reduce(BigDecimal.ZERO,BigDecimal::add);
    }

    private static List<Allocation> allocate(Connection db,long shop,long product,BigDecimal quantity,
                                              boolean sale,boolean consume) throws SQLException {
        String expiry = sale ? " AND sale_price IS NOT NULL AND (expiry_date IS NULL OR expiry_date >= TRUNC(SYSDATE))" : "";
        var batches = shop == 0 ? rows(db,"""
            SELECT b.id,b.shop_id,b.quantity,b.unit_cost,b.sale_price,b.supplier_id,
                   b.purchase_order_id,b.received_at,b.expiry_date
            FROM IMS_PRODUCT_BATCH b JOIN IMS_SHOP h ON h.id=b.shop_id
            WHERE b.product_id=? AND b.quantity>0 AND b.sale_price IS NOT NULL AND h.active=1 AND h.warehouse=0
            AND (b.expiry_date IS NULL OR b.expiry_date >= TRUNC(SYSDATE))
            ORDER BY b.arrived_at NULLS FIRST,b.id FOR UPDATE OF b.quantity
            """,product) : rows(db,"""
            SELECT id,shop_id,quantity,unit_cost,sale_price,supplier_id,purchase_order_id,received_at,expiry_date
            FROM IMS_PRODUCT_BATCH WHERE shop_id=? AND product_id=? AND quantity>0
            """ + expiry + " ORDER BY " + FIFO_ORDER + " FOR UPDATE",shop,product);
        var allocations = plan(batches,quantity);
        if (consume) {
            for (var batch : allocations) {
                update(db,"UPDATE IMS_PRODUCT_BATCH SET quantity=quantity-? WHERE id=?",batch.quantity(),batch.id());
            }
        }
        return allocations;
    }

    static List<Allocation> plan(List<Map<String,Object>> batches,BigDecimal quantity) {
        BigDecimal left = quantity;
        List<Allocation> taken = new ArrayList<>();
        for (var batch : batches) {
            if (left.signum() == 0) break;
            BigDecimal available = number(batch,"quantity");
            if (available.signum() <= 0) continue;
            BigDecimal units = left.min(available);
            long id = number(batch,"id").longValueExact();
            taken.add(new Allocation(id,units,number(batch,"unit_cost"),batch.get("sale_price")==null ? null : number(batch,"sale_price"),number(batch,"shop_id").longValueExact(),batch.get("supplier_id"),
                    batch.get("purchase_order_id"),batch.get("received_at"),batch.get("expiry_date")));
            left = left.subtract(units);
        }
        if (left.signum() != 0) throw new Problem(409,"Insufficient sellable stock for the requested quantity.");
        return taken;
    }

    static BigDecimal cost(List<Allocation> allocations) {
        BigDecimal total = BigDecimal.ZERO;
        for (var allocation : allocations) total = total.add(allocation.cost().multiply(allocation.quantity()));
        return total;
    }
}
