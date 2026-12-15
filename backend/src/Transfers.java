package com.inventory;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import static com.inventory.Server.*;

class Transfers {
    static Object run(Connection db,User user,String action,Map<String,String> data) throws SQLException {
        staff(user);
        if (action.equals("list")) return rows(db,"""
            SELECT t.id,s.name source_shop,d.name destination_shop,p.name product,
                   l.quantity,p.unit,t.status,t.reason,t.notes,t.created_at,t.completed_at
            FROM IMS_TRANSFER t JOIN IMS_TRANSFER_DETAIL l ON l.transfer_id=t.id
            JOIN IMS_SHOP s ON s.id=t.from_shop_id JOIN IMS_SHOP d ON d.id=t.to_shop_id
            JOIN IMS_PRODUCT p ON p.id=l.product_id ORDER BY t.id DESC,p.name
            """);
        return unknown();
    }
}
