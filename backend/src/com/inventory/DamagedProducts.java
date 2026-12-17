package com.inventory;

import java.sql.*;
import java.util.Map;
import static com.inventory.Server.*;

class DamagedProducts {

    static Object run(Connection db, User user,
                      String action, Map<String, String> data)
                      throws SQLException {

        staff(user);

        if (action.equals("list")) {
            return list(db);
        }

        if (action.equals("add")) {
            return add(db, user, data);
        }

        return unknown();
    }


    // Show damaged products
    static Object list(Connection db) throws SQLException {

        String sql = "SELECT id, product_name product, "
                   + "shop_name shop, quantity, reason, "
                   + "loss, created_at, reported_by "
                   + "FROM V_DAMAGED_PRODUCTS "
                   + "ORDER BY id DESC";

        return rows(db, sql);
    }


    // Add damaged product
    static Object add(Connection db, User user,
                      Map<String, String> data)
                      throws SQLException {

        long shop = id(data, "shop_id");

        long product = id(data, "product_id");

        var count = Inventory.productQuantity(db, product, field(data, "quantity"));

        Inventory.lock(db, product);

        String reason = field(data, "reason");
        Inventory.lockActiveShop(db,shop);
        var loss = Batches.cost(Batches.take(db,shop,product,count,false)).setScale(2, java.math.RoundingMode.HALF_UP);
        update(db,"INSERT INTO IMS_MOVEMENT(kind,product_id,shop_id,quantity,actor_id,reason,loss) VALUES('DAMAGE',?,?,?,?,?,?)",
                product,shop,count,user.id(),reason,loss);

        return Map.of("loss", loss);
    }
}
