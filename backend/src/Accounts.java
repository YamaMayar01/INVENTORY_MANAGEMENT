package com.inventory;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import com.sun.net.httpserver.HttpExchange;

import static com.inventory.Server.*;

class Accounts {

    // Validate Password
    static String password(Map<String, String> data) {

        String password = data.getOrDefault("password", "");

        if (password.length() < 8 ||
            password.length() > 120 ||
            password.isBlank()) {

            throw new Problem(400,
                "Password must contain 8 to 120 characters.");
        }

        return password;
    }
    // Create Account
static long create(Connection db, String role, Long parent,
                   Map<String, String> data) throws SQLException {

    String sql = """
        INSERT INTO IMS_ACCOUNT
        (role, parent_id, name, username, password,
         email, phone, address)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """;

    return insert(db, sql,
        role,
        parent,
        field(data, "name"),
        field(data, "username"),
        Passwords.hash(password(data)),
        data.get("email"),
        data.get("phone"),
        data.get("address")
    );
}
        // Login
static Object login(Connection db, HttpExchange exchange,
                    Map<String, String> data) throws SQLException {

    String role = field(data, "role");
    String username = field(data, "username");
    String password = data.get("password");

    String sql = """
        SELECT id, name, password
        FROM IMS_ACCOUNT
        WHERE role = ?
        AND username = ?
        AND active = 1
        FOR UPDATE
        """;

    var accounts = rows(db, sql, role, username);

    if (accounts.isEmpty()) {
        throw new Problem(401, "Incorrect username or password.");
    }

    var account = accounts.get(0);

    if (!Passwords.matches(password, (String) account.get("password"))) {
        throw new Problem(401, "Incorrect username or password.");
    }

    long userId = number(account, "id").longValue();
    String name = account.get("name").toString();

    User user = new User(
        userId, role, name, Instant.now().plusSeconds(28800)
    );

    sessions.entrySet().removeIf(
        s -> s.getValue().expires().isBefore(Instant.now())
    );

    sessions.remove(token(exchange));

    String key = UUID.randomUUID().toString();

    sessions.put(key, user);

    exchange.getResponseHeaders().add(
        "Set-Cookie",
        sessionCookieName(exchange) + "=" + key
        + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=28800"
    );

    return Map.of("role", role);
}

    // Customer Signup
static Object signup(Connection db, Map<String, String> data)
                     throws SQLException {

    if (!password(data).equals(data.get("confirmPassword"))) {
        throw new Problem(400, "Passwords do not match.");
    }

    field(data, "email");
    field(data, "phone");
    field(data, "address");

    long account = create(db, "CUSTOMER", null, data);

    update(db, """
        INSERT INTO IMS_LOG (actor_id, action, details)
        VALUES (?, ?, ?)
        """, account, "auth/signup",
        "IMS_ACCOUNT INSERT | ROW ID=" + account
        + " | COLUMNS ID,ROLE,PARENT_ID,NAME,USERNAME,PASSWORD,EMAIL,PHONE,ADDRESS,"
        + "ACTIVE,DISCOUNT,DISCOUNT_START,DISCOUNT_END,DISCOUNT_ACTIVE");

    return ok();
}
// Logout
static Object logout(HttpExchange exchange) {

    sessions.remove(token(exchange));

    exchange.getResponseHeaders().add(
        "Set-Cookie",
        sessionCookieName(exchange)
        + "=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0"
    );

    return ok();
}

// Login, Signup and Logout
static Object auth(Connection db, HttpExchange exchange,
                   String action, Map<String, String> data)
                   throws SQLException {

    switch (action) {

        case "login":
            return login(db, exchange, data);

        case "signup":
            return signup(db, data);

        case "logout":
            return logout(exchange);

        case "list":
            User user = requireUser(db, exchange);
            return Map.of("role", user.role(), "name", user.name());

        default:
            return unknown();
    }
}
// Change Password
static void setPassword(Connection db, long accountId,
                        String password) throws SQLException {

    update(db,
        "UPDATE IMS_ACCOUNT SET password = ? WHERE id = ?",
        Passwords.hash(password), accountId
    );

    sessions.entrySet().removeIf(
        s -> s.getValue().id() == accountId
    );
}

// Edit Account
static Object edit(Connection db, long accountId,
                   Map<String, String> data) throws SQLException {

    update(db, """
        UPDATE IMS_ACCOUNT
        SET name = ?, email = ?, phone = ?, address = ?
        WHERE id = ?
        """,
        field(data, "name"),
        data.get("email"),
        data.get("phone"),
        data.get("address"),
        accountId
    );

    if (!data.getOrDefault("password", "").isEmpty()) {
        setPassword(db, accountId, password(data));
    }

    return ok();
}
// Deactivate Account
static Object delete(Connection db, long accountId)
                     throws SQLException {

    update(db,
        "UPDATE IMS_ACCOUNT SET active = 0 WHERE id = ?",
        accountId
    );

    return ok();
}
// Account List
static Object list(Connection db, User user, String role,
                   Map<String, String> data) throws SQLException {

    String search = "%" +
        data.getOrDefault("q", "").toLowerCase(Locale.ROOT) + "%";

    if (role.equals("ADMIN")) {

        String sql = """
            SELECT a.id, a.name, a.monthly_salary,

            CASE WHEN t.id IS NOT NULL
            THEN 1 ELSE 0 END can_manage,

            CASE WHEN a.id = ? AND a.parent_id IS NULL
            THEN 1 ELSE 0 END can_change_root_password

            FROM IMS_ACCOUNT a

            LEFT JOIN (
                SELECT id FROM IMS_ACCOUNT
                START WITH parent_id = ?
                CONNECT BY NOCYCLE PRIOR id = parent_id
            ) t ON t.id = a.id

            WHERE a.role = 'ADMIN'
            AND a.active = 1
            AND LOWER(a.name) LIKE ?
            ORDER BY a.name
            """;

        return rows(db, sql, user.id(), user.id(), search);
    }

    String columns = "id, name";

    if (user.admin() && role.equals("EMPLOYEE")) {
        columns += ", monthly_salary";
    }

    String sql = "SELECT " + columns + """
         FROM IMS_ACCOUNT
         WHERE role = ?
         AND active = 1
         AND LOWER(name) LIKE ?
         ORDER BY name
         """;

    return rows(db, sql, role, search);
}
// Account Details
static Object detail(Connection db, long accountId,
                     String role) throws SQLException {

    String columns =
        "id, name, username, email, phone, address, parent_id";

    if (!role.equals("CUSTOMER")) {
        columns += ", monthly_salary";
    }

    String sql = "SELECT " + columns + """
         FROM IMS_ACCOUNT
         WHERE id = ?
         AND role = ?
         AND active = 1
         """;

    return one(db, sql, accountId, role);
}
// Check Admin Permission
static void checkAdmin(Connection db, User user,
                       long target) throws SQLException {

    String sql = """
        SELECT id FROM IMS_ACCOUNT
        WHERE id = ? AND id <> ?
        START WITH parent_id = ?
        CONNECT BY NOCYCLE PRIOR id = parent_id
        """;

    if (rows(db, sql, target, user.id(), user.id()).isEmpty()) {
        throw new Problem(403,
            "Only descendants can be changed.");
    }
}
    

}