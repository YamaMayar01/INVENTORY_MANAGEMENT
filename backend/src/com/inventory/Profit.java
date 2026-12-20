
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
            return "1".equals(data.get("dashboard")) ? dashboard(db, data) : report(db, data);
        }

        if (action.equals("report")) {
            return "1".equals(data.get("dashboard")) ? dashboard(db, data) : report(db, data);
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

    private static Object dashboard(Connection db, Map<String, String> data) throws SQLException {
        String mask = period(data);
        LocalDate date = selectedDate(data);
        var history = new ArrayList<Map<String, Object>>();
        for (int offset = -6; offset <= 0; offset++) {
            LocalDate day = shift(date, mask, offset);
            var point = new TreeMap<>(reportFor(db, mask, day).get(0));
            point.put("date", day.toString());
            history.add(point);
        }
        var summary = history.get(history.size() - 1);
        var today = reportFor(db, "DD", selectedDate(Map.of())).get(0);
        return Map.of("summary", summary, "trend", history, "transactions", today, "date", date.toString());
    }

    private static java.util.List<Map<String, Object>> reportFor(Connection db, String mask, LocalDate date)
            throws SQLException {
        LocalDate start = switch (mask) {
            case "MM" -> date.withDayOfMonth(1);
            case "YYYY" -> date.withDayOfYear(1);
            default -> date;
        };
        String sql = """
            WITH bounds AS (SELECT CAST(? AS DATE) start_day, CAST(? AS DATE) end_day FROM dual)
            SELECT revenue,
                   cost_of_sold_items,
                   revenue - cost_of_sold_items AS gross_profit,
                   damage,
                   operating_expenses, sales_count, purchase_count, expense_count, damaged_count,

                   cost_of_sold_items + damage + operating_expenses
                       total_expenses,

                   GREATEST(
                       revenue - cost_of_sold_items - damage - operating_expenses, 0
                   ) net_profit,

                   GREATEST(
                       cost_of_sold_items + damage + operating_expenses - revenue, 0
                   ) net_loss

            FROM (

                SELECT

                    NVL((
                        SELECT SUM(total)
                        FROM IMS_ORDERS
                        WHERE kind = 'SALE'
                        AND received_at >= start_day AND received_at < end_day
                    ), 0) revenue,

                    NVL((
                        SELECT SUM(COALESCE((SELECT SUM(b.quantity*b.unit_cost) FROM IMS_SALES_BATCH b WHERE b.order_id=l.order_id AND b.product_id=l.product_id),l.quantity*l.unit_cost))

                        FROM IMS_ORDER_ITEMS l

                        JOIN IMS_ORDERS o
                            ON o.id = l.order_id

                        WHERE o.kind = 'SALE'
                        AND o.received_at >= start_day AND o.received_at < end_day
                    ), 0) cost_of_sold_items,

                    NVL((
                        SELECT SUM(loss)
                        FROM IMS_MOVEMENT m
                        WHERE m.kind = 'DAMAGE'
                        -- The original sale already includes the cost of these returned items.
                        AND NOT EXISTS (SELECT 1 FROM IMS_SALE_RETURN r WHERE r.loss_id = m.id)
                        AND m.created_at >= start_day AND m.created_at < end_day
                    ), 0) damage,
                    NVL((SELECT SUM(amount) FROM IMS_EXPENSE WHERE expense_date >= start_day AND expense_date < end_day),0) operating_expenses,
                    (SELECT COUNT(*) FROM IMS_ORDERS WHERE kind='SALE' AND received_at >= start_day AND received_at < end_day) sales_count,
                    (SELECT COUNT(*) FROM IMS_ORDERS WHERE kind='PURCHASE' AND received_at >= start_day AND received_at < end_day) purchase_count,
                    (SELECT COUNT(*) FROM IMS_EXPENSE WHERE expense_date >= start_day AND expense_date < end_day) expense_count,
                    (SELECT COUNT(*) FROM IMS_MOVEMENT WHERE kind='DAMAGE' AND created_at >= start_day AND created_at < end_day) damaged_count

                FROM bounds
            )
            """;

        return rows(db, sql, Date.valueOf(start), Date.valueOf(shift(start, mask, 1)));
    }
}
