package com.inventory;

import java.sql.*;

public class Connn {

    public static Connection open() throws SQLException {

        String url = "jdbc:oracle:thin:@//localhost:1521/xepdb1";

        String username = "inventory_user7";

        String password = System.getenv("INVENTORY_DB_PASSWORD");

        Connection db = DriverManager.getConnection(
            url, username, password
        );

        return db;
    }

    public static void main(String[] args) throws Exception {

        try (Connection db = open()) {
            System.out.println("Database Connected");
            if (args.length > 0 && args[0].equals("--check-schema")) {
                try {
                    checkSchema(db);
                } catch (SQLException missing) {
                    if (missing.getErrorCode() != 942) throw missing;
                    System.out.println("IMS schema is incomplete. Completing the installation...");
                    SchemaInstaller.install(db);
                    checkSchema(db);
                }
                for (var migration : SchemaInstaller.readCommands(java.nio.file.Path.of("database/PRODUCT_UNITS.sql"))) {
                    try (var statement = db.createStatement()) {
                        statement.execute(migration.sql());
                    }
                }
                for (var migration : SchemaInstaller.readCommands(java.nio.file.Path.of("database/SALES_RETURNS.sql"))) {
                    try (var statement = db.createStatement()) {
                        statement.execute(migration.sql());
                    }
                }
                for (var migration : SchemaInstaller.readCommands(java.nio.file.Path.of("database/SHOP_STOCK_LIMITS.sql"))) {
                    try (var statement = db.createStatement()) {
                        statement.execute(migration.sql());
                    }
                }
                for (var migration : SchemaInstaller.readCommands(java.nio.file.Path.of("database/STOCK_MANAGEMENT.sql"))) {
                    try (var statement = db.createStatement()) {
                        statement.execute(migration.sql());
                    }
                }
                Audit.install(db);
                System.out.println("IMS schema check passed");
            }
        }
    }

    private static void checkSchema(Connection db) throws SQLException {
                try (Statement statement = db.createStatement()) {
                    for (String table : new String[]{"IMS_PRODUCT_BATCH","IMS_SALES_BATCH",
                            "IMS_EXPENSE","IMS_TRANSFER","IMS_TRANSFER_DETAIL","IMS_SALES_ORDER",
                            "VW_SALES_LINE_COST","V_DAMAGED_PRODUCTS","V_DAILY_OPERATIONS"}) {
                        try (ResultSet result = statement.executeQuery("SELECT 1 FROM " + table + " WHERE 1=0")) {
                            // Preparing this query confirms the expected object exists in the connected schema.
                        } catch (SQLException error) {
                            throw new SQLException("Required Oracle object unavailable: " + table,
                                    error.getSQLState(), error.getErrorCode(), error);
                        }
                    }
                }
    }
}
