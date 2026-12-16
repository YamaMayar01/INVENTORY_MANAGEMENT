package com.inventory;

import java.math.BigDecimal;
import java.sql.Connection;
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
}
