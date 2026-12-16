package com.inventory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.format.DateTimeParseException;
import java.time.ZoneId;
import java.time.YearMonth;
import java.time.LocalDate;
import java.sql.Date;
import java.sql.SQLException;
import java.util.Map;

import static com.inventory.Server.*;

class Payroll {
    static Object run(Connection db, User user, String action, Map<String, String> data) throws SQLException {
        admin(user);
        return switch (action) {
            case "list" -> rows(db, """
                SELECT a.name employee, a.role, TO_CHAR(p.salary_month,'YYYY-MM') salary_month,
                       e.amount, TO_CHAR(e.expense_date,'YYYY-MM-DD') paid_on,
                       s.name location, actor.name recorded_by
                FROM IMS_PAYROLL p
                JOIN IMS_EXPENSE e ON e.id = p.expense_id
                JOIN IMS_ACCOUNT a ON a.id = p.account_id
                JOIN IMS_SHOP s ON s.id = e.shop_id
                JOIN IMS_ACCOUNT actor ON actor.id = e.actor_id
                ORDER BY e.expense_date DESC, e.id DESC
                """);
            case "options" -> rows(db, """
                SELECT id, name, role, username, monthly_salary FROM IMS_ACCOUNT
                WHERE role IN ('ADMIN','EMPLOYEE') AND active=1 AND monthly_salary IS NOT NULL
                ORDER BY name, id
                """);
            default -> unknown();
        };
    }

    static BigDecimal monthlySalary(Map<String, String> data) {
        var salary = money(data, "monthly_salary");
        if (salary.signum() <= 0) throw new Problem(400, "Enter a positive monthly salary.");
        return salary;
    }

    private static void validateEmployeeAndDates(Connection db, Map<String, String> data) throws SQLException {
        long accountId = id(data, "account_id");
        YearMonth month;
        LocalDate paidOn;
        try {
            month = YearMonth.parse(field(data, "salary_month"));
            paidOn = LocalDate.parse(field(data, "paid_on"));
        } catch (DateTimeParseException invalidDate) {
            throw new Problem(400, "Enter a valid salary month and payment date.");
        }
        var today = LocalDate.now(ZoneId.of("Asia/Kabul"));
        if (paidOn.isAfter(today)) throw new Problem(400, "The payment date cannot be in the future.");

        var eligible = rows(db, """
            SELECT name, monthly_salary FROM IMS_ACCOUNT
            WHERE id=? AND role IN ('ADMIN','EMPLOYEE') AND active=1
            FOR UPDATE
            """, accountId);
        if (eligible.isEmpty()) throw new Problem(400, "Select an active administrator or employee.");

        var account = eligible.get(0);
        if (account.get("monthly_salary") == null) {
            throw new Problem(409, "Set a monthly salary for this account before recording payment.");
        }
    }

    private static void preventDuplicatePayment(Connection db, long accountId, YearMonth month) throws SQLException {
        Date salaryMonth = Date.valueOf(month.atDay(1));
        if (!rows(db, "SELECT expense_id FROM IMS_PAYROLL WHERE account_id=? AND salary_month=?",
                accountId, salaryMonth).isEmpty()) {
            throw new Problem(409, "A salary payment is already recorded for this person and month.");
        }
    }
}
