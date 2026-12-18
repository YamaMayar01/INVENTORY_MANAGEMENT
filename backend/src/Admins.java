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

        // Change the root admin password
        if (action.equals("change-root-password")) {

            // Get and validate the new password
            String newPassword = Accounts.password(data);

            // Check password confirmation
            if (!newPassword.equals(data.get("confirm_password"))) {
                throw new Problem(400, "Passwords do not match.");
            }

            // Find the active root admin in the database
            var accounts = rows(db, """
                SELECT password FROM IMS_ACCOUNT
                WHERE id = ?
                AND role = 'ADMIN'
                AND active = 1
                AND parent_id IS NULL
                FOR UPDATE
                """, user.id());

            // Check root admin permission
            if (accounts.isEmpty()) {
                throw new Problem(403, "Root admin access required.");
            }

            // Get the stored password hash
            String oldPassword =
                (String) accounts.get(0).get("password");

            // Verify the current password
            if (!Passwords.matches(
                    data.get("current_password"), oldPassword)) {

                throw new Problem(400, "Incorrect current password.");
            }

            // Hash and save the new password
            Accounts.setPassword(db, user.id(), newPassword);

            // Return success message
            return Map.of("message", "Root password changed.");
        }

        // Add, edit, delete, list and manage admin accounts
        return Accounts.manage(db, user, "ADMIN", action, data);
    }
}