package com.inventory;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import static com.inventory.Server.*;

class Expenses {
    static Object run(Connection db,User user,String action,Map<String,String> data) throws SQLException {
        admin(user);
        if (action.equals("list")) return rows(db,"""
            SELECT e.id,s.name shop,e.description,e.amount,e.expense_date,a.name recorded_by
            FROM IMS_EXPENSE e JOIN IMS_SHOP s ON s.id=e.shop_id JOIN IMS_ACCOUNT a ON a.id=e.actor_id
            ORDER BY e.expense_date DESC,e.id DESC
            """);
        if (action.equals("add")) {
            long shop = id(data,"shop_id");
            Inventory.lockActiveShop(db,shop);
            var amount = money(data,"amount");
            if (amount.signum() <= 0) throw new Problem(400,"Enter a positive expense amount.");
            var date = java.sql.Date.valueOf(field(data,"expense_date"));
            update(db,"INSERT INTO IMS_EXPENSE(shop_id,actor_id,description,amount,expense_date) VALUES(?,?,?,?,?)",
                    shop,user.id(),field(data,"description"),amount,date);
            return ok();
        }
        return unknown();
    }
}
