package com.inventory;

import java.sql.*;
import java.util.Map;

import static com.inventory.Server.*;

class Admins {

    // Manage admin accounts
    static Object run(Connection db, User user, String action,
                      Map<String, String> data) throws SQLException {

        // Check if the user is an admin
        admin(user);

        // Add, edit, delete, list and manage admin accounts
        return Accounts.manage(db, user, "ADMIN", action, data);
    }
}