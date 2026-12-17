package com.inventory;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.inventory.Server.call;
import static com.inventory.Server.rows;

final class Audit {
    private static final List<String> TABLES = List.of(
        "IMS_ACCOUNT", "IMS_CATEGORY", "IMS_EXPENSE", "IMS_MOVEMENT", "IMS_ORDER_ITEMS",
        "IMS_ORDERS", "IMS_PAYMENT", "IMS_PAYROLL", "IMS_PRODUCT", "IMS_PRODUCT_BATCH", "IMS_SALES_BATCH", "IMS_SALE_RETURN",
        "IMS_SHOP", "IMS_STOCK", "IMS_SUPPLIER", "IMS_SUPPLIER_RETURN", "IMS_TRANSFER", "IMS_TRANSFER_DETAIL"
    );

    static void begin(Connection db, long actor, String action) throws SQLException {
        call(db, "BEGIN DBMS_APPLICATION_INFO.SET_MODULE('IMS', ?); DBMS_SESSION.SET_IDENTIFIER(?); END;",
                action, Long.toString(actor));
    }

    static void install(Connection db) throws SQLException {
        for (String table : TABLES) {
            var columns = names(rows(db, """
                SELECT column_name FROM user_tab_columns
                WHERE table_name = ? ORDER BY column_id
                """, table));
            var keys = names(rows(db, """
                SELECT cc.column_name FROM user_constraints c
                JOIN user_cons_columns cc ON cc.constraint_name = c.constraint_name
                WHERE c.table_name = ? AND c.constraint_type = 'P' ORDER BY cc.position
                """, table));
            if (columns.isEmpty() || keys.isEmpty()) {
                throw new SQLException("Audit requires a primary key for " + table);
            }

            String trigger = "IMS_AUD_" + table.substring(4);
            try (var statement = db.createStatement()) {
                statement.execute(triggerSql(trigger, table, columns, keys));
            }
            var errors = rows(db, """
                SELECT line, text FROM user_errors
                WHERE name = ? AND type = 'TRIGGER' AND attribute = 'ERROR' ORDER BY sequence
                """, trigger);
            if (!errors.isEmpty()) throw new SQLException("Audit trigger " + trigger + ": " + errors);
        }
    }

    private static List<String> names(List<Map<String, Object>> rows) {
        return rows.stream().map(row -> (String) row.get("column_name")).toList();
    }

    private static String rowKey(List<String> keys, String record) {
        return keys.stream()
            .map(key -> "'" + key + "=' || " + record + "." + key)
            .collect(Collectors.joining(" || ', ' || "));
    }

    static String triggerSql(String trigger, String table, List<String> columns, List<String> keys) {
        String changes = columns.stream().map(column -> """
                IF :OLD.%1$s <> :NEW.%1$s
                   OR (:OLD.%1$s IS NULL AND :NEW.%1$s IS NOT NULL)
                   OR (:OLD.%1$s IS NOT NULL AND :NEW.%1$s IS NULL) THEN
                    v_columns := v_columns || '%1$s,';
                END IF;
            """.formatted(column)).collect(Collectors.joining());

        return """
            CREATE OR REPLACE TRIGGER %s
            AFTER INSERT OR UPDATE OR DELETE ON %s
            FOR EACH ROW
            DECLARE
                v_action VARCHAR2(100) := SYS_CONTEXT('USERENV', 'ACTION');
                v_actor NUMBER;
                v_operation VARCHAR2(6);
                v_key VARCHAR2(250);
                v_columns VARCHAR2(1000);
            BEGIN
                IF SYS_CONTEXT('USERENV', 'MODULE') = 'IMS'
                   AND SYS_CONTEXT('USERENV', 'CLIENT_IDENTIFIER') IS NOT NULL THEN
                    v_actor := TO_NUMBER(SYS_CONTEXT('USERENV', 'CLIENT_IDENTIFIER'));
                    IF INSERTING THEN
                        v_operation := 'INSERT';
                        v_key := %s;
                        v_columns := '%s';
                    ELSIF DELETING THEN
                        v_operation := 'DELETE';
                        v_key := %s;
                        v_columns := '%s';
                    ELSE
                        v_operation := 'UPDATE';
                        v_key := %s;
                        IF v_key <> (%s) THEN
                            v_key := (%s) || ' -> ' || v_key;
                        END IF;
            %s
                    END IF;
                    IF v_columns IS NOT NULL THEN
                        INSERT INTO IMS_LOG (actor_id, action, details)
                        VALUES (v_actor, v_action, '%s ' || v_operation || ' | ROW ' || v_key
                                || ' | COLUMNS ' || RTRIM(v_columns, ','));
                    END IF;
                END IF;
            END;
            """.formatted(trigger, table, rowKey(keys, ":NEW"), String.join(",", columns),
                rowKey(keys, ":OLD"), String.join(",", columns), rowKey(keys, ":NEW"),
                rowKey(keys, ":OLD"), rowKey(keys, ":OLD"), changes, table);
    }
}
