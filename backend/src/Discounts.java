
package com.inventory;

import java.sql.*;
import java.util.Map;
import java.math.BigDecimal;

import static com.inventory.Server.*;

class Discounts {

    static Object run(Connection db, User user,
                      String action, Map<String, String> data)
                      throws SQLException {

        admin(user);

        if (action.equals("list")) {
            return list(db);
        }

        if (action.equals("edit")) {
            return edit(db, data);
        }

        return unknown();
    }


    // Show customer discounts
    static Object list(Connection db) throws SQLException {

        String sql = "SELECT id, name, discount, "
                   + "discount_start, discount_end, discount_active "
                   + "FROM IMS_ACCOUNT "
                   + "WHERE role = 'CUSTOMER' AND active = 1 "
                   + "ORDER BY name";

        return rows(db, sql);
    }


    // Edit customer discount
    static Object edit(Connection db, Map<String, String> data)
                       throws SQLException {

        long customerId = id(data, "id");

        String startDate = field(data, "discount_start");

        String endDate = field(data, "discount_end");

        Date start = Date.valueOf(startDate);

        Date end = Date.valueOf(endDate);

        BigDecimal percent = money(data, "discount");


        var today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kabul"));
        if (start.toLocalDate().isBefore(today)) {
            throw new Problem(400, "Discount start cannot be in the past.");
        }

        if (end.before(start)) {

            throw new Problem(400, "Discount end cannot be before the start date.");
        }


        // Check discount percentage
        if (percent.compareTo(BigDecimal.ZERO) < 0 ||
            percent.compareTo(BigDecimal.valueOf(100)) > 0) {

            throw new Problem(400, "Invalid discount percentage.");
        }


        // Check discount status
        int status = quantity(data, "discount_active", 0);

        int active;

        if (status == 1) {
            active = 1;
        } else {
            active = 0;
        }


        // Update customer discount
        String sql = "UPDATE IMS_ACCOUNT "
                   + "SET discount = ?, "
                   + "discount_start = ?, "
                   + "discount_end = ?, "
                   + "discount_active = ? "
                   + "WHERE id = ? "
                   + "AND role = 'CUSTOMER' AND active = 1";

        int result = update(db, sql,
                            percent, start, end,
                            active, customerId);


        // Check customer
        if (result == 0) {

            throw new Problem(404, "Customer unavailable.");
        }

        return ok();
    }
}
