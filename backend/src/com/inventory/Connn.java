package com.inventory;

import java.sql.*;

public class Connn {

    public static Connection open() throws SQLException {

        String url = "jdbc:oracle:thin:@//localhost:1521/xepdb1";

        String username = System.getenv("INVENTORY_DB_USER");
        if (username == null || username.isBlank()) username = "IMS1";

        String password = System.getenv("INVENTORY_DB_PASSWORD");

        Connection db = DriverManager.getConnection(
            url, username, password
        );

        return db;
    }

    public static void main(String[] args) throws Exception {

        try (Connection db = open()) {

            System.out.println("Database Connected");

        }
    }
}