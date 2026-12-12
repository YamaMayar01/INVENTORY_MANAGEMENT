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

    

}