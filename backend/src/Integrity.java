package com.inventory;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;

import static com.inventory.Server.*;

final class Integrity {
    enum Entry {
        PAYMENT("IMS_PAYMENT","IMS_PAYMENT_REQ_UQ"),
        DAMAGE("IMS_MOVEMENT","IMS_MOVEMENT_REQ_UQ"),
        CUSTOMER_RETURN("IMS_SALE_RETURN","IMS_SALE_RETURN_REQ_UQ"),
        SUPPLIER_RETURN("IMS_SUPPLIER_RETURN","IMS_SUPPLIER_RETURN_REQ_UQ"),
        EXPENSE("IMS_EXPENSE","IMS_EXPENSE_REQ_UQ");

        final String table;
        final String index;

        Entry(String table,String index) {
            this.table=table;
            this.index=index;
        }
    }

    static void install(Connection db) throws SQLException {
        for (Entry entry : Entry.values()) {
            Orders.installDdl(db,"ALTER TABLE " + entry.table + " ADD (REQUEST_ID VARCHAR2(36))");
            Orders.installDdl(db,"CREATE UNIQUE INDEX " + entry.index + " ON " + entry.table + "(REQUEST_ID)");
        }
    }

    static String requestId(Map<String,String> data) {
        String value=field(data,"request_id");
        try {
            if (value.length()!=36) throw new IllegalArgumentException();
            return UUID.fromString(value).toString();
        } catch (IllegalArgumentException error) {
            throw new Problem(400,"Request ID must be a valid UUID. Refresh the form and try again.");
        }
    }

    static boolean alreadyRecorded(Connection db,Entry entry,long actor,String request) throws SQLException {
        return !rows(db,"SELECT id FROM " + entry.table + " WHERE actor_id=? AND request_id=?",actor,request).isEmpty();
    }

    static String optionalContact(Map<String,String> data,String key) {
        String value=data.getOrDefault(key,"").strip();
        if (value.isEmpty()) return null;
        if (key.equals("email") && (value.length()>160 || !value.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")))
            throw new Problem(400,"Enter a valid email address.");
        if (key.equals("phone") && (value.length()>40 || !value.matches("\\+?[0-9() .-]+")
                || value.replaceAll("[^0-9]","").length()<7))
            throw new Problem(400,"Enter a phone number with at least seven digits.");
        return value;
    }
}
