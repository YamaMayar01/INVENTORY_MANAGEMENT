package com.inventory;

import java.sql.*;
import java.util.Map;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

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

    // Validate date
    static Date parseDate(String value) {

        try {
            if (value == null ||
                !value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                throw new IllegalArgumentException();
            }

            LocalDate date = LocalDate.parse(value);

            if (date.getYear() < 1) {
                throw new IllegalArgumentException();
            }

            return Date.valueOf(date);

        } catch (DateTimeParseException | IllegalArgumentException e) {

            throw new Problem(400,
                "Enter a valid date (YYYY-MM-DD).");
        }
    }

    // Show customer discounts
    static Object list(Connection db) throws SQLException {

        String sql = """
            SELECT id, name, discount,
                   discount_start, discount_end,
                   discount_active
            FROM IMS_ACCOUNT
            WHERE role = 'CUSTOMER' AND active = 1
            ORDER BY name
            """;

        return rows(db, sql);
    }

    // Edit customer discount
    static Object edit(Connection db, Map<String, String> data)
                       throws SQLException {

        long customerId = id(data, "id");

        Date start = parseDate(data.get("discount_start"));
        Date end = parseDate(data.get("discount_end"));

        BigDecimal percent = money(data, "discount");

        LocalDate today = LocalDate.now(
            ZoneId.of("Asia/Kabul")
        );

        boolean pastStart = start.toLocalDate().isBefore(today);

        // Validate date range
        if (end.before(start)) {

            throw new Problem(400,
                "End date cannot be before start date.");
        }

        // Validate discount percentage
        if (percent.compareTo(BigDecimal.ZERO) < 0 ||
            percent.compareTo(BigDecimal.valueOf(100)) > 0) {

            throw new Problem(400,
                "Invalid discount percentage.");
        }

        // Validate discount status
        String status = data.get("discount_active");

        if (!"0".equals(status) && !"1".equals(status)) {

            throw new Problem(400,
                "Discount status must be 0 or 1.");
        }

        int active = Integer.parseInt(status);

        // Update existing customer discount
        String sql = """
            UPDATE IMS_ACCOUNT
            SET discount = ?,
                discount_start = ?,
                discount_end = ?,
                discount_active = ?
            WHERE id = ?
            AND role = 'CUSTOMER'
            AND active = 1
            AND (? = 0 OR TRUNC(discount_start) = ?)
            """;

        int result = update(db, sql,
            percent, start, end, active,
            customerId, pastStart ? 1 : 0, start
        );

        if (result == 0) {

            var customers = rows(db, """
                SELECT id FROM IMS_ACCOUNT
                WHERE id = ?
                AND role = 'CUSTOMER'
                AND active = 1
                """, customerId);

            if (customers.isEmpty()) {
                throw new Problem(404,
                    "Customer unavailable.");
            }

            throw new Problem(400,
                "Keep the existing start date or select a new date.");
        }

        return ok();
    }
}