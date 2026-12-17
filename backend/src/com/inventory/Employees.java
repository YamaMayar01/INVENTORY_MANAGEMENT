package com.inventory;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;

import static com.inventory.Server.*;

class Employees {

    // Manage employee accounts
    static Object run(Connection db, User user, String action,
                      Map<String, String> data) throws SQLException {

        // Check if the user is an admin
        admin(user);

        // Manage employees using the Accounts class
        return Accounts.manage(db, user, "EMPLOYEE", action, data);
    }
}
