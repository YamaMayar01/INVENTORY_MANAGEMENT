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
    
}