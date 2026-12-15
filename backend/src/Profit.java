package com.inventory;

import java.sql.*;
import java.util.Map;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.TreeMap;
import static com.inventory.Server.*;

class Profit {

    // Select report period
    static String period(Map<String, String> data) {

        String period = data.getOrDefault("period", "day");

        if (period.equals("day")) {
            return "DD";
        }

        if (period.equals("month")) {
            return "MM";
        }

        if (period.equals("year")) {
            return "YYYY";
        }

        throw new IllegalArgumentException();
    }


    // Main method
    static Object run(Connection db, User user,
                      String action, Map<String, String> data)
                      throws SQLException {

        admin(user);

        if (action.equals("list")) {
            return report(db, data);
        }

        if (action.equals("report")) {
            return report(db, data);
        }

        return unknown();
    }


    // Calculate profit and loss
    static Object report(Connection db,
                         Map<String, String> data)
                         throws SQLException {

        return reportFor(db, period(data), selectedDate(data));
    }

    private static LocalDate selectedDate(Map<String, String> data) {
        String date = data.get("date");
        return date == null || date.isBlank()
            ? LocalDate.now(ZoneId.of("Asia/Kabul")) : Date.valueOf(date).toLocalDate();
    }

    private static LocalDate shift(LocalDate date, String mask, int offset) {
        return switch (mask) {
            case "MM" -> date.plusMonths(offset);
            case "YYYY" -> date.plusYears(offset);
            default -> date.plusDays(offset);
        };
    }

}
