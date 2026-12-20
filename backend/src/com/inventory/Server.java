package com.inventory;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.time.Instant;

public class Server {
    // Store the signed-in user and session expiry.
    record User(long id, String role, String name, Instant expires) {
        boolean admin() { return role.equals("ADMIN"); }
        boolean customer() { return role.equals("CUSTOMER"); }
    }

    // Keep active login sessions in memory.
    static final Map<String, User> sessions = new java.util.concurrent.ConcurrentHashMap<>();
    // Track changes so the frontend can refresh.
    private static final java.util.concurrent.atomic.AtomicLong revision = new java.util.concurrent.atomic.AtomicLong();
    // Locate the frontend folder.
    static final Path frontend = Path.of("frontend").toAbsolutePath().normalize();

    // Start three local servers for separate login sessions.
    public static void main(String[] args) throws Exception {
        try (Connection db = Connn.open()) {
            Batches.installPricing(db);
            Orders.installPurchaseSchema(db);
            Transfers.installSchema(db);
            Inventory.installLocationLimits(db);
            Integrity.install(db);
        }
        List<String> welcomeAddresses = new ArrayList<>();
        for (int preferredPort : new int[]{8080, 8081, 8082}) {
            HttpServer server;
            try {
                server = HttpServer.create(new InetSocketAddress("127.0.0.1", preferredPort), 0);
            } catch (BindException occupied) {
                server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            }
            server.createContext("/", Server::handle);
            server.start();
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
            welcomeAddresses.add(url);
            System.out.println("Inventory is ready. Open " + url);
        }
        if (Arrays.asList(args).contains("--edge")) openWelcomeTabs(welcomeAddresses);
    }

    // Open the welcome pages in Microsoft Edge when requested.
    private static void openWelcomeTabs(List<String> welcomeAddresses) {
        try {
            for (String variable : List.of("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA")) {
                String directory = System.getenv(variable);
                if (directory == null) continue;
                Path edge = Path.of(directory, "Microsoft", "Edge", "Application", "msedge.exe");
                if (Files.isRegularFile(edge)) {
                    List<String> command = new ArrayList<>(List.of(edge.toString(), "--new-window"));
                    command.addAll(welcomeAddresses);
                    new ProcessBuilder(command).start();
                    return;
                }
            }
            for (String welcomeAddress : welcomeAddresses) {
                new ProcessBuilder("rundll32.exe", "url.dll,FileProtocolHandler",
                        "microsoft-edge:" + welcomeAddress).start();
            }
        } catch (IOException error) {
            System.err.println("Could not open Edge. Use the welcome page addresses printed above.");
        }
    }

    // Receive HTTP requests and return responses.
    static void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        try {
            if (!path.startsWith("/api/")) {
                if (!exchange.getRequestMethod().equals("GET")) throw new Problem(405,"Use GET.");
                serve(exchange, path);
                return;
            }

            if (path.equals("/api/revision/list") && exchange.getRequestMethod().equals("GET")) {
                String session = token(exchange);
                User user = session == null ? null : sessions.get(session);
                if (user == null || !user.expires().isAfter(Instant.now())) throw new Problem(401, "Sign in required.");
                send(exchange, 200, "application/json", json(Map.of("revision", revision.get())));
                return;
            }

            String[] parts = path.substring(5).split("/");
            String tab = parts[0];
            String action = parts.length == 2 ? parts[1] : "list";
            String method = exchange.getRequestMethod();
            if (!(method.equals("POST") || method.equals("GET"))) throw new Problem(405,"Unsupported method.");
            Map<String,String> data = new HashMap<>();
            decode(exchange.getRequestURI().getRawQuery(), data);
            if (method.equals("POST")) {
                String origin = exchange.getRequestHeaders().getFirst("Origin");
                if (origin != null && !origin.equals("http://127.0.0.1:" + exchange.getLocalAddress().getPort()))
                    throw new Problem(403,"Invalid origin.");
                byte[] body = exchange.getRequestBody().readNBytes(65537);
                if (body.length > 65536) throw new Problem(413,"Form too large.");
                decode(new String(body,StandardCharsets.UTF_8), data);
            } else if (!Set.of("list","detail","options","report","history","batch-stock").contains(action)) {
                throw new Problem(405,"Use POST.");
            }

            boolean changesData = method.equals("POST")
                && !(tab.equals("sales") && action.equals("quote-cart"));

            // Run the request inside a database transaction.
            try (Connection db = Connn.open()) {
                db.setAutoCommit(false);
                Object result;
                try {
                    if (tab.equals("auth")) result = Accounts.auth(db, exchange, action, data);
                    else {
                        User user = requireUser(db, exchange);
                        if (changesData) Audit.begin(db, user.id(), tab + "/" + action);
                        result = route(db, user, tab, action, data);
                    }
                    // Save changes only when the request succeeds.
                    db.commit();
                    if (changesData && (!tab.equals("auth") || action.equals("signup"))) {
                        revision.incrementAndGet();
                    }
                } catch (Exception error) {
                    // Undo changes if the request fails.
                    db.rollback();
                    throw error;
                }
                send(exchange,200,"application/json",json(result));
            }
        } catch (Problem error) {
            send(exchange,error.status,"application/json",json(Map.of("error",error.getMessage())));
        } catch (IllegalArgumentException error) {
            send(exchange,400,"application/json",json(Map.of("error","Check the form values.")));
        } catch (SQLException error) {
            handleDatabaseError(exchange, error);
        } catch (Exception error) {
            error.printStackTrace();
            send(exchange,500,"application/json",json(Map.of("error","Unexpected server error.")));
        } finally {
            exchange.close();
        }
    }

    // Send each API request to its feature class.
    static Object route(Connection db, User user, String tab, String action,
                        Map<String, String> data) throws SQLException {
        return switch (tab) {
            case "employees" -> Employees.run(db,user,action,data);
            case "admins" -> Admins.run(db,user,action,data);
            case "customers" -> Customers.run(db,user,action,data);
            case "products" -> Products.run(db,user,action,data);
            case "inventory" -> Inventory.run(db,user,action,data);
            case "shops" -> Shops.run(db,user,action,data);
            case "suppliers" -> Suppliers.run(db,user,action,data);
            case "purchase" -> PurchaseOrders.run(db,user,action,data);
            case "returns" -> SaleReturns.run(db,user,action,data);
            case "supplier-returns" -> SupplierReturns.run(db,user,action,data);
            case "sales" -> SalesOrders.run(db,user,action,data);
            case "discounts" -> Discounts.run(db,user,action,data);
            case "profit" -> Profit.run(db,user,action,data);
            case "damage" -> DamagedProducts.run(db,user,action,data);
            case "operations" -> DailyOperations.run(db,user,action,data);
            case "notifications" -> Notifications.run(db,user,action,data);
            case "batches" -> Batches.run(db,user,action,data);
            case "expenses" -> Expenses.run(db,user,action,data);
            case "payroll" -> Payroll.run(db,user,action,data);
            case "transfers" -> Transfers.run(db,user,action,data);
            default -> throw new Problem(404,"Unknown tab.");
        };
    }

    // Convert Oracle errors into useful frontend messages.
    // Receive HTTP requests and return responses.
    static void handleDatabaseError(HttpExchange exchange, SQLException error) throws IOException {
        System.err.println("Oracle error " + error.getErrorCode() + ": " + error.getMessage());
        if (error.getErrorCode() == 904 && String.valueOf(error.getMessage()).contains("\"WAREHOUSE\"")) {
            send(exchange,503,"application/json",json(Map.of("error","Warehouse setup is missing. Run database/warehouse.sql using the same Oracle account as the application.")));
            return;
        }
        if (error.getErrorCode() == 904 && String.valueOf(error.getMessage()).contains("\"STOCK_ALARM\"")) {
            send(exchange,503,"application/json",json(Map.of("error","Stock alarm setup is missing. Run database/stock_alarm.sql as the application Oracle user.")));
            return;
        }
        if (error.getErrorCode() == 904 && String.valueOf(error.getMessage()).contains("\"MAX_QUANTITY\"")) {
            send(exchange,503,"application/json",json(Map.of("error","Maximum quantity setup is missing. Run database/warehouse.sql using the same Oracle account as the application.")));
            return;
        }
        if (error.getErrorCode() == 1 && String.valueOf(error.getMessage()).contains("IMS_SINGLE_WAREHOUSE")) {
            send(exchange,409,"application/json",json(Map.of("error","A central warehouse already exists. Add a retail shop or use the existing warehouse.")));
            return;
        }
        int status = Set.of(1,1400,1438,2290,2291,2292,12899).contains(error.getErrorCode()) ? 409 : 503;
        if (error.getErrorCode() == 2290 && String.valueOf(error.getMessage()).matches("(?s).*IMS_STOCK_(MAX_QTY|CAPACITY|LIMIT_PAIR)_CK.*")) {
            send(exchange,409,"application/json",json(Map.of("error","The resulting stock would exceed the maximum quantity for this product and shop.")));
            return;
        }
        send(exchange,status,"application/json",json(Map.of("error",status==409 ? "Data conflicts with an existing record or a field limit." : "Oracle request failed. Check the server terminal.")));
    }

    // Send frontend files and prevent access outside the frontend folder.
    static void serve(HttpExchange exchange, String path) throws IOException {
        Path file = frontend.resolve(path.equals("/") ? "index.html" : path.substring(1)).normalize();
        if (!file.startsWith(frontend) || !Files.isRegularFile(file) || !file.toRealPath().startsWith(frontend.toRealPath()))
            throw new Problem(404,"File not found.");
        String name = file.getFileName().toString();
        if (name.endsWith(".png")) {
            exchange.getResponseHeaders().set("Content-Type", "image/png");
            exchange.sendResponseHeaders(200, Files.size(file));
            try (var output = exchange.getResponseBody()) {
                Files.copy(file, output);
            }
            return;
        }
        String type = name.endsWith(".css") ? "text/css" : name.endsWith(".js") ? "application/javascript" : "text/html";
        send(exchange,200,type,Files.readString(file));
    }

    // Send an HTTP response with UTF-8 text.
    static void send(HttpExchange exchange,int status,String type,String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type",type+"; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control","no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options","nosniff");
        exchange.sendResponseHeaders(status,bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    // Convert URL-encoded form fields into a map.
    static void decode(String form,Map<String,String> data) {
        if (form == null || form.isEmpty()) return;
        for (String entry : form.split("&")) {
            String[] pair = entry.split("=",2);
            data.put(URLDecoder.decode(pair[0],StandardCharsets.UTF_8),
                pair.length == 2 ? URLDecoder.decode(pair[1],StandardCharsets.UTF_8) : "");
        }
    }

    // Use a different cookie name for each server port.
    static String sessionCookieName(HttpExchange exchange) {
        return "ims_" + exchange.getLocalAddress().getPort();
    }

    // Read the session token from the browser cookie.
    static String token(HttpExchange exchange) {
        String prefix = sessionCookieName(exchange) + "=";
        String cookies = exchange.getRequestHeaders().getFirst("Cookie");
        if (cookies != null) for (String cookie : cookies.split(";")) {
            String value = cookie.strip();
            if (value.startsWith(prefix)) return value.substring(prefix.length());
        }
        return "";
    }

    // Check session expiry and whether the account is active.
    static User requireUser(Connection db,HttpExchange exchange) throws SQLException {
        User user = sessions.get(token(exchange));
        if (user == null || user.expires().isBefore(Instant.now()) ||
                rows(db,"select id from IMS_ACCOUNT where id=? and active=1",user.id()).isEmpty()) {
            sessions.remove(token(exchange));
            throw new Problem(401,"Please sign in.");
        }
        return user;
    }

    // Prepare SQL with parameters to prevent SQL injection.
    static PreparedStatement statement(Connection db,String sql,Object... values) throws SQLException {
        PreparedStatement stmt = db.prepareStatement(sql);
        try {
            bind(stmt,values);
            return stmt;
        } catch (SQLException error) {
            stmt.close();
            throw error;
        }
    }

    // Set the values of SQL placeholders.
    static void bind(PreparedStatement stmt,Object... values) throws SQLException {
        for (int i=0;i<values.length;i++) stmt.setObject(i+1,values[i]);
    }

    // Execute an INSERT, UPDATE or DELETE statement.
    static int update(Connection db,String sql,Object... values) throws SQLException {
        try (var stmt = statement(db,sql,values)) { return stmt.executeUpdate(); }
    }

    // Insert a record and return its generated ID.
    static long insert(Connection db,String sql,Object... values) throws SQLException {
        try (var stmt = db.prepareStatement(sql,new String[]{"ID"})) {
            bind(stmt,values);
            stmt.executeUpdate();
            try (var keys = stmt.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Missing generated ID");
                return keys.getLong(1);
            }
        }
    }

    // Read query results as a list of maps.
    static List<Map<String,Object>> rows(Connection db,String sql,Object... values) throws SQLException {
        try (var stmt = statement(db,sql,values); var result = stmt.executeQuery()) {
            var rows = new ArrayList<Map<String,Object>>();
            var columns = result.getMetaData();
            while (result.next()) {
                var row = new LinkedHashMap<String,Object>();
                for (int i=1;i<=columns.getColumnCount();i++) {
                    Object value = result.getObject(i);
                    if (value != null && !(value instanceof Number) && !(value instanceof String)) value = result.getString(i);
                    row.put(columns.getColumnLabel(i).toLowerCase(Locale.ROOT),value);
                }
                rows.add(row);
            }
            return rows;
        }
    }

    // Return the first record or report that it is missing.
    static Map<String,Object> one(Connection db,String sql,Object... values) throws SQLException {
        var list = rows(db,sql,values);
        if (list.isEmpty()) throw new Problem(404,"Record unavailable.");
        return list.get(0);
    }

    // Read a required form field.
    static String field(Map<String,String> data,String key) {
        String value = data.getOrDefault(key,"").strip();
        if (value.isEmpty()) throw new Problem(400,"Missing "+key+".");
        return value;
    }

    static java.sql.Date formDate(Map<String,String> data,String key) {
        String value=field(data,key);
        try {
            if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw new IllegalArgumentException();
            var date=java.time.LocalDate.parse(value);
            if (date.getYear()<1) throw new IllegalArgumentException();
            return java.sql.Date.valueOf(date);
        } catch (IllegalArgumentException | java.time.DateTimeException error) {
            throw new Problem(400,"Enter a valid " + key.replace('_',' ') + " (YYYY-MM-DD).");
        }
    }

    // Validate a positive record ID.
    static long id(Map<String,String> data,String key) {
        String input=field(data,key);
        try {
            long value=Long.parseLong(input);
            if (value<1) throw new NumberFormatException();
            return value;
        } catch (NumberFormatException error) {
            throw new Problem(400,"Select a valid " + key.replace("_id","").replace('_',' ') + ".");
        }
    }

    // Validate a quantity within the allowed range.
    static int quantity(Map<String,String> data,String key, int minimum) {
        String input=field(data,key);
        try {
            int value=Integer.parseInt(input);
            if (value<minimum || value>999999999) throw new NumberFormatException();
            return value;
        } catch (NumberFormatException error) {
            throw new Problem(400,key.replace('_',' ') + " must be a whole number from " + minimum + " to 999,999,999.");
        }
    }

    static java.math.BigDecimal decimal(String value,String label) {
        if (value==null || value.length()>32 || !value.matches("[+-]?(?:[0-9]+(?:\\.[0-9]+)?|\\.[0-9]+)"))
            throw new Problem(400,"Enter a valid number for " + label + ".");
        return new java.math.BigDecimal(value);
    }

    // Validate a nonnegative monetary amount with two decimal places.
    static java.math.BigDecimal money(Map<String,String> data,String key) {
        String label=key.replace('_',' ');
        final java.math.BigDecimal value;
        try {
            value=decimal(field(data,key),label).setScale(2,java.math.RoundingMode.UNNECESSARY);
        } catch (ArithmeticException error) {
            throw new Problem(400,"Use up to two decimal places for " + label + ".");
        }
        if (value.signum()<0 || value.precision()>12)
            throw new Problem(400,label + " must be between 0 and 9,999,999,999.99 AFN.");
        return value;
    }

    // Convert a database value to a decimal number.
    static java.math.BigDecimal number(Map<String,Object> row,String key) {
        return new java.math.BigDecimal(row.get(key).toString());
    }

    // Allow administrators only.
    static void admin(User user) {
        if (!user.admin()) throw new Problem(403,"Administrator access required.");
    }

    // Reject customer accounts.
    static void staff(User user) {
        if (user.customer()) throw new Problem(403,"Staff access required.");
    }

    // Return a success message.
    static Object ok() { return Map.of("message","Saved."); }

    // Report an unsupported action.
    static Object unknown() { throw new Problem(404,"Unknown action."); }

    // Convert Java values to JSON without an external library.
    static String json(Object value) {
        if (value == null) return "null";
        if (value instanceof Number || value instanceof Boolean) return value.toString();
        if (value instanceof Map<?,?> map) {
            var items = new StringJoiner(",","{","}");
            map.forEach((key,item) -> items.add(json(key)+":"+json(item)));
            return items.toString();
        }
        if (value instanceof Iterable<?> list) {
            var items = new StringJoiner(",","[","]");
            list.forEach(item -> items.add(json(item)));
            return items.toString();
        }
        var out = new StringBuilder("\"");
        for (char c : value.toString().toCharArray()) {
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 32) out.append(String.format("\\u%04x",(int)c));
            else out.append(c);
        }
        return out.append('"').toString();
    }

    // Store an HTTP error status and message.
    static class Problem extends RuntimeException {
        final int status;
        Problem(int status,String message) { super(message); this.status=status; }
    }
    // Execute an Oracle stored procedure.
    static void call(Connection db, String sql, Object... values) throws SQLException {
        try (CallableStatement procedure = db.prepareCall(sql)) {
            bind(procedure, values);
            procedure.execute();
        }
    }
}
