import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.security.SecureRandom;

public class ApiServer {
    private static final int MAX_REQUEST_BYTES = 3_000_000;
    private static final Map<String, Integer> SESSIONS =
            new ConcurrentHashMap<>();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Set<String> PUBLIC_FILES = Set.of(
            "index.html", "auth.html", "dashboard.html", "matches.html",
            "my-reports.html", "notifications.html", "report-found.html", "report-lost.html",
            "css/style.css", "js/app.js", "js/data.js");
    private static final Set<String> CATEGORIES = Set.of(
            "Electronics", "Bags", "Documents", "Accessories",
            "Books", "Clothing", "Keys", "Other");
    private static final Set<String> LOCATIONS = Set.of(
            "Library", "Canteen", "CSE Block", "Exam Hall",
            "Hostel", "Sports Ground", "Auditorium", "Parking");

    public static void main(String[] args) throws IOException {
        try {
            DBConnection.initializeSchema();
        } catch (SQLException e) {
            System.err.println("Could not initialize the SmartFind database: "
                    + e.getMessage());
            System.err.println("Check MySQL is running and configure "
                    + "SMARTFIND_DB_URL, SMARTFIND_DB_USER, and "
                    + "SMARTFIND_DB_PASSWORD if needed.");
            System.exit(1);
            return;
        }

        int port = Integer.parseInt(setting("PORT", "8080"));
        HttpServer server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", port), 0);
        server.setExecutor(Executors.newFixedThreadPool(12));

        server.createContext("/api/test", exchange -> handleApi(exchange, () -> {
            requireMethod(exchange, "GET");
            sendJson(exchange, 200, Map.of(
                    "success", true,
                    "message", "SmartFind AI backend is running"));
        }));
        server.createContext("/api/register",
                exchange -> handleApi(exchange, () -> register(exchange)));
        server.createContext("/api/login",
                exchange -> handleApi(exchange, () -> login(exchange)));
        server.createContext("/api/reset-password",
                exchange -> handleApi(exchange, () -> resetPassword(exchange)));
        server.createContext("/api/logout",
                exchange -> handleApi(exchange, () -> logout(exchange)));
        server.createContext("/api/items",
                exchange -> handleApi(exchange, () -> items(exchange)));
        server.createContext("/api/notifications",
                exchange -> handleApi(exchange, () -> notifications(exchange)));
        server.createContext("/api/handover-requests",
                exchange -> handleApi(exchange, () -> handoverRequests(exchange)));
        server.createContext("/", ApiServer::serveStatic);

        server.start();
        System.out.println("SmartFind AI server running at http://127.0.0.1:"
                + port);
    }

    private static void register(HttpExchange exchange) throws Exception {
        requireMethod(exchange, "POST");
        Map<String, String> form = readForm(exchange);
        String name = required(form, "name", "Name", 120);
        String rollNumber = required(form, "rollNumber", "Roll number", 80);
        String email = required(form, "email", "Email", 254).toLowerCase();
        String password = required(form, "password", "Password", 200);
        if (!email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new IllegalArgumentException("Enter a valid email address.");
        }
        if (password.length() < 6) {
            throw new IllegalArgumentException(
                    "Password must contain at least 6 characters.");
        }

        User user = new User(name, rollNumber, email, password);
        try {
            RegisterUser.registerOrThrow(user);
        } catch (SQLException e) {
            if (e.getSQLState() != null && e.getSQLState().startsWith("23")) {
                sendJson(exchange, 409, error(
                        "That email or roll number is already registered."));
                return;
            }
            throw e;
        }

        User createdUser = RegisterUser.findByEmail(email);
        if (createdUser == null) {
            throw new SQLException("Registered account could not be loaded.");
        }
        sendJson(exchange, 201, sessionResponse(createdUser));
    }

    private static void login(HttpExchange exchange) throws Exception {
        requireMethod(exchange, "POST");
        Map<String, String> form = readForm(exchange);
        String email = required(form, "email", "Email", 254).toLowerCase();
        String password = required(form, "password", "Password", 200);
        User user = LoginUser.authenticateOrThrow(email, password);
        if (user == null) {
            sendJson(exchange, 401, error("Invalid email or password."));
            return;
        }
        sendJson(exchange, 200, sessionResponse(user));
    }

    private static void resetPassword(HttpExchange exchange) throws Exception {
        requireMethod(exchange, "POST");
        Map<String, String> form = readForm(exchange);
        String email = required(form, "email", "Email", 254).toLowerCase();
        String currentPassword = required(
                form, "currentPassword", "Current password", 200);
        String newPassword = required(
                form, "newPassword", "New password", 200);
        String confirmation = required(
                form, "confirmation", "Password confirmation", 200);
        if (!newPassword.equals(confirmation)) {
            throw new IllegalArgumentException("Passwords do not match.");
        }
        ResetPassword.reset(email, currentPassword, newPassword);
        sendJson(exchange, 200, Map.of(
                "success", true,
                "message", "Password reset successfully."));
    }

    private static void logout(HttpExchange exchange) throws Exception {
        requireMethod(exchange, "POST");
        String token = bearerToken(exchange);
        SESSIONS.remove(token);
        sendJson(exchange, 200, Map.of("success", true));
    }

    private static void items(HttpExchange exchange) throws Exception {
        String method = exchange.getRequestMethod().toUpperCase();
        String path = exchange.getRequestURI().getPath();
        if ("/api/items".equals(path) && "GET".equals(method)) {
            boolean mine = "true".equalsIgnoreCase(
                    queryParameters(exchange).get("mine"));
            Integer userId = mine ? authenticatedUser(exchange) : null;
            sendJson(exchange, 200, ItemStore.list(userId));
            return;
        }

        if ("/api/items".equals(path) && "POST".equals(method)) {
            int userId = authenticatedUser(exchange);
            Map<String, String> fields = readForm(exchange);
            fields.put("type", required(fields, "type", "Report type", 10)
                    .toLowerCase());
            if (!fields.get("type").equals("lost")
                    && !fields.get("type").equals("found")) {
                throw new IllegalArgumentException(
                        "Report type must be lost or found.");
            }
            fields.put("title", required(fields, "title", "Item name", 160));
            fields.put("category", required(fields, "category", "Category", 60));
            fields.put("location", required(fields, "location", "Location", 120));
            if (!CATEGORIES.contains(fields.get("category"))) {
                throw new IllegalArgumentException(
                        "Select a valid item category.");
            }
            if (!LOCATIONS.contains(fields.get("location"))) {
                throw new IllegalArgumentException(
                        "Select a valid campus location.");
            }
            fields.put("description",
                    required(fields, "description", "Description", 2000));
            String date = required(fields, "date", "Date", 10);
            if (!ItemStore.validDate(date)
                    || LocalDate.parse(date).isAfter(LocalDate.now())) {
                throw new IllegalArgumentException(
                        "Enter a valid date that is not in the future.");
            }
            String image = fields.getOrDefault("image", "");
            if (image.length() > 1_100_000
                    || (!image.isEmpty()
                    && !image.matches("^data:image/(png|jpeg|gif|webp);base64,[A-Za-z0-9+/=]+$"))) {
                throw new IllegalArgumentException(
                        "The image must be a supported image under 800 KB.");
            }
            fields.put("image", image.isEmpty() ? null : image);
            ItemStore.Creation creation = ItemStore.create(userId, fields);
            sendJson(exchange, 201, Map.of(
                    "success", true,
                    "id", creation.getItemId(),
                    "matchesCreated", creation.getMatchCount(),
                    "message", "Report submitted."));
            return;
        }

        String itemId = path.startsWith("/api/items/")
                ? path.substring("/api/items/".length()) : "";
        if (itemId.isEmpty() || itemId.contains("/")) {
            sendJson(exchange, 404, error("Item endpoint not found."));
            return;
        }
        long id;
        try {
            id = Long.parseLong(itemId);
            if (id < 1) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid item ID.");
        }
        int userId = authenticatedUser(exchange);
        if ("PUT".equals(method)) {
            String status = required(readForm(exchange), "status", "Status", 20);
            if (!status.equals("Open") && !status.equals("Resolved")) {
                throw new IllegalArgumentException("Invalid report status.");
            }
            if (!ItemStore.setStatus(id, userId, status)) {
                sendJson(exchange, 404, error("Your report was not found."));
                return;
            }
            sendJson(exchange, 200, Map.of("success", true));
            return;
        }
        if ("DELETE".equals(method)) {
            if (!ItemStore.delete(id, userId)) {
                sendJson(exchange, 404, error("Your report was not found."));
                return;
            }
            sendJson(exchange, 200, Map.of("success", true));
            return;
        }
        sendJson(exchange, 405, error("Method not allowed."));
    }

    private static void notifications(HttpExchange exchange) throws Exception {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod().toUpperCase();
        int userId = authenticatedUser(exchange);
        if ("/api/notifications".equals(path) && "GET".equals(method)) {
            boolean unreadOnly = "true".equalsIgnoreCase(
                    queryParameters(exchange).get("unread"));
            sendJson(exchange, 200,
                    MatchNotificationService.list(userId, unreadOnly));
            return;
        }

        String notificationId = path.startsWith("/api/notifications/")
                ? path.substring("/api/notifications/".length()) : "";
        if ("PUT".equals(method) && !notificationId.isEmpty()
                && !notificationId.contains("/")) {
            int id;
            try {
                id = Integer.parseInt(notificationId);
                if (id < 1) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid notification ID.");
            }
            if (!MatchNotificationService.markRead(id, userId)) {
                sendJson(exchange, 404, error("Notification was not found."));
                return;
            }
            sendJson(exchange, 200, Map.of("success", true));
            return;
        }
        sendJson(exchange, 405, error("Method not allowed."));
    }

    private static void handoverRequests(HttpExchange exchange)
            throws Exception {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod().toUpperCase();
        int userId = authenticatedUser(exchange);

        if ("/api/handover-requests".equals(path) && "GET".equals(method)) {
            sendJson(exchange, 200, HandoverRequestService.list(userId));
            return;
        }

        if ("/api/handover-requests".equals(path) && "POST".equals(method)) {
            Map<String, String> fields = readForm(exchange);
            long lostItemId = positiveId(
                    required(fields, "lostItemId", "Lost report", 20),
                    "lost report");
            long foundItemId = positiveId(
                    required(fields, "foundItemId", "Found report", 20),
                    "found report");
            long requestId = HandoverRequestService.create(
                    userId, lostItemId, foundItemId);
            sendJson(exchange, 201, Map.of(
                    "success", true,
                    "id", requestId,
                    "message", "Your request was sent to the other report owner. "
                            + "If accepted, meet at Campus Security to complete the handover."));
            return;
        }

        String requestIdValue = path.startsWith("/api/handover-requests/")
                ? path.substring("/api/handover-requests/".length()) : "";
        if ("PUT".equals(method) && !requestIdValue.isEmpty()
                && !requestIdValue.contains("/")) {
            long requestId = positiveId(requestIdValue, "request");
            String status = required(readForm(exchange), "status", "Decision", 20);
            if (!HandoverRequestService.decide(requestId, userId, status)) {
                sendJson(exchange, 404, error(
                        "This pending request was not found or is no longer available."));
                return;
            }
            sendJson(exchange, 200, Map.of("success", true));
            return;
        }

        sendJson(exchange, 405, error("Method not allowed."));
    }

    private static long positiveId(String value, String label) {
        try {
            long id = Long.parseLong(value);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
            // Report the same validation message for non-numeric and non-positive IDs.
        }
        throw new IllegalArgumentException("Invalid " + label + " ID.");
    }

    private static Map<String, Object> sessionResponse(User user) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(bytes);
        SESSIONS.put(token, user.getUserId());

        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("id", user.getUserId());
        profile.put("name", user.getName());
        profile.put("rollNumber", user.getRollNumber());
        profile.put("email", user.getEmail());
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", true);
        response.put("token", token);
        response.put("user", profile);
        return response;
    }

    private static int authenticatedUser(HttpExchange exchange) {
        String userToken = bearerToken(exchange);
        Integer userId = SESSIONS.get(userToken);
        if (userId == null) {
            throw new SecurityException("Please sign in again.");
        }
        return userId;
    }

    private static String bearerToken(HttpExchange exchange) {
        String authorization = exchange.getRequestHeaders()
                .getFirst("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new SecurityException("Please sign in.");
        }
        return authorization.substring("Bearer ".length()).trim();
    }

    private static void handleApi(HttpExchange exchange, ApiAction action)
            throws IOException {
        addApiHeaders(exchange);
        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        }
        try {
            action.run();
        } catch (MethodNotAllowedException e) {
            sendJson(exchange, 405, error(e.getMessage()));
        } catch (SecurityException e) {
            sendJson(exchange, 401, error(e.getMessage()));
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, error(e.getMessage()));
        } catch (Exception e) {
            System.err.println("API request failed: " + e.getMessage());
            sendJson(exchange, 500, error(
                    "The request could not be completed. Please try again."));
        }
    }

    private static Map<String, String> readForm(HttpExchange exchange)
            throws IOException {
        byte[] body = exchange.getRequestBody().readNBytes(
                MAX_REQUEST_BYTES + 1);
        if (body.length > MAX_REQUEST_BYTES) {
            throw new IllegalArgumentException("Request is too large.");
        }
        Map<String, String> form = new HashMap<>();
        String encoded = new String(body, StandardCharsets.UTF_8);
        if (encoded.isEmpty()) {
            return form;
        }
        for (String pair : encoded.split("&")) {
            String[] parts = pair.split("=", 2);
            String key = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
            String value = parts.length == 2
                    ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "";
            form.put(key, value);
        }
        return form;
    }

    private static Map<String, String> queryParameters(HttpExchange exchange) {
        Map<String, String> parameters = new HashMap<>();
        String query = exchange.getRequestURI().getRawQuery();
        if (query == null || query.isEmpty()) {
            return parameters;
        }
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            parameters.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                    parts.length == 2
                            ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "");
        }
        return parameters;
    }

    private static String required(Map<String, String> fields, String key,
            String label, int maxLength) {
        String value = fields.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " is required.");
        }
        value = value.trim();
        if (value.length() > maxLength) {
            throw new IllegalArgumentException(
                    label + " must be no more than " + maxLength + " characters.");
        }
        return value;
    }

    private static void requireMethod(HttpExchange exchange, String method) {
        if (!method.equalsIgnoreCase(exchange.getRequestMethod())) {
            throw new MethodNotAllowedException(method + " method required.");
        }
    }

    private static Map<String, Object> error(String message) {
        return Map.of("success", false, "message", message);
    }

    private static void addApiHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods",
                "GET, POST, PUT, DELETE, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers",
                "Content-Type, Authorization");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
    }

    private static void sendJson(HttpExchange exchange, int status, Object body)
            throws IOException {
        byte[] bytes = Json.stringify(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type",
                "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private static void serveStatic(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
            exchange.sendResponseHeaders(405, -1);
            exchange.close();
            return;
        }
        String requestPath = exchange.getRequestURI().getPath();
        if (requestPath.startsWith("/api/")) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        if (requestPath.equals("/")) {
            requestPath = "/index.html";
        }
        String relativePath = requestPath.substring(1);
        if (!PUBLIC_FILES.contains(relativePath)) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        Path webRoot = Paths.get(setting("SMARTFIND_WEB_ROOT", "."))
                .toAbsolutePath().normalize();
        Path file = webRoot.resolve(relativePath).normalize();
        if (!file.startsWith(webRoot) || !Files.isRegularFile(file)) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        byte[] content = Files.readAllBytes(file);
        String type = contentType(file);
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        if ("HEAD".equalsIgnoreCase(method)) {
            exchange.sendResponseHeaders(200, -1);
        } else {
            exchange.sendResponseHeaders(200, content.length);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(content);
            }
        }
    }

    private static String contentType(Path file) {
        String name = file.getFileName().toString().toLowerCase();
        if (name.endsWith(".html")) return "text/html; charset=UTF-8";
        if (name.endsWith(".css")) return "text/css; charset=UTF-8";
        if (name.endsWith(".js")) return "text/javascript; charset=UTF-8";
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg";
        if (name.endsWith(".svg")) return "image/svg+xml";
        if (name.endsWith(".ico")) return "image/x-icon";
        return "application/octet-stream";
    }

    private static String setting(String name, String fallback) {
        String value = System.getenv(name);
        return value == null ? fallback : value;
    }

    @FunctionalInterface
    private interface ApiAction {
        void run() throws Exception;
    }

    private static final class MethodNotAllowedException
            extends RuntimeException {
        private MethodNotAllowedException(String message) {
            super(message);
        }
    }
}
