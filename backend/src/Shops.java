package com.inventory;

import java.sql.*;
import java.util.Map;

import static com.inventory.Server.*;

class Shops {

    // Add new shop or warehouse
    static Object add(Connection db,
                      Map<String, String> data)
                      throws SQLException {

        String name = field(data, "name");

        String address = data.get("address");

        int warehouse = 0;

        if ("1".equals(data.get("warehouse"))) {
            warehouse = 1;
        }

        requireUniqueName(db, name, 0);

        String sql = """
            INSERT INTO IMS_SHOP
            (name, address, warehouse)
            VALUES (?, ?, ?)
            """;

        update(db, sql, name, address, warehouse);

        return ok();
    }


    // Check duplicate shop name
    static void requireUniqueName(Connection db,
                                  String name,
                                  long currentId)
                                  throws SQLException {

        // Lock table
        try (Statement statement = db.createStatement()) {

            statement.execute(
                "LOCK TABLE IMS_SHOP IN EXCLUSIVE MODE"
            );
        }


        // Find duplicate name
        String sql = """
            SELECT id
            FROM IMS_SHOP

            WHERE id <> ?
            AND active = 1
            AND LOWER(TRIM(name)) = LOWER(TRIM(?))
            """;

        if (!rows(db, sql, currentId, name).isEmpty()) {

            throw new Problem(409,
                "This name is already used by a shop or warehouse. Choose a different name.");
        }
    }
}