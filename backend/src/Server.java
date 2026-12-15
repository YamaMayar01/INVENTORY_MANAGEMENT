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

        if (Arrays.asList(args).contains("--edge"))
            openWelcomeTabs(welcomeAddresses);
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
    
}