import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

public final class DBConnection {
    private static final String DEFAULT_URL =
            "jdbc:mysql://localhost:3306/smartfind_ai?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";

    private DBConnection() {
    }

    public static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(
                setting("SMARTFIND_DB_URL", DEFAULT_URL),
                setting("SMARTFIND_DB_USER", "root"),
                setting("SMARTFIND_DB_PASSWORD", ""));
    }

    public static void initializeSchema() throws SQLException {
        String url = setting("SMARTFIND_DB_URL", DEFAULT_URL);
        try (Connection connection = getConnection()) {
            createTables(connection);
        } catch (SQLException e) {
            if (e.getErrorCode() != 1049) {
                throw e;
            }
            createDatabase(url);
            try (Connection connection = getConnection()) {
                createTables(connection);
            }
        }
        try (Connection connection = getConnection()) {
            ensureColumn(connection, "items", "image_data", "MEDIUMTEXT NULL");
            ensureColumn(connection, "items", "status",
                    "VARCHAR(20) NOT NULL DEFAULT 'Open'");
            ensureColumn(connection, "items", "created_at",
                    "TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP");
            ensureVarcharSize(connection, "users", "name", 120);
            ensureVarcharSize(connection, "users", "roll_number", 80);
            ensureVarcharSize(connection, "users", "email", 254);
            ensureVarcharSize(connection, "items", "report_type", 10);
            ensureVarcharSize(connection, "items", "item_name", 160);
            ensureVarcharSize(connection, "items", "category", 60);
            ensureVarcharSize(connection, "items", "location", 120);
        }
    }

    private static void createTables(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS users (
                        user_id INT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        name VARCHAR(120) NOT NULL,
                        roll_number VARCHAR(80) NOT NULL UNIQUE,
                        email VARCHAR(254) NOT NULL UNIQUE,
                        password VARCHAR(255) NOT NULL,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS items (
                        item_id INT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        user_id INT NOT NULL,
                        report_type VARCHAR(10) NOT NULL,
                        item_name VARCHAR(160) NOT NULL,
                        category VARCHAR(60) NOT NULL,
                        description TEXT NOT NULL,
                        location VARCHAR(120) NOT NULL,
                        report_date DATE NOT NULL,
                        image_data MEDIUMTEXT NULL,
                        status VARCHAR(20) NOT NULL DEFAULT 'Open',
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        CONSTRAINT fk_items_user FOREIGN KEY (user_id)
                            REFERENCES users(user_id) ON DELETE CASCADE,
                        INDEX idx_items_type_status (report_type, status),
                        INDEX idx_items_user (user_id)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS notifications (
                        notification_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        recipient_user_id INT NOT NULL,
                        item_id INT NOT NULL,
                        matched_item_id INT NOT NULL,
                        match_score INT NOT NULL,
                        is_read BOOLEAN NOT NULL DEFAULT FALSE,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        UNIQUE KEY uq_notification_match
                            (recipient_user_id, item_id, matched_item_id),
                        CONSTRAINT fk_notification_recipient
                            FOREIGN KEY (recipient_user_id) REFERENCES users(user_id)
                            ON DELETE CASCADE,
                        CONSTRAINT fk_notification_item
                            FOREIGN KEY (item_id) REFERENCES items(item_id)
                            ON DELETE CASCADE,
                        CONSTRAINT fk_notification_matched_item
                            FOREIGN KEY (matched_item_id) REFERENCES items(item_id)
                            ON DELETE CASCADE,
                        INDEX idx_notifications_recipient
                            (recipient_user_id, is_read, created_at)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS handover_requests (
                        request_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        requester_user_id INT NOT NULL,
                        recipient_user_id INT NOT NULL,
                        lost_item_id INT NOT NULL,
                        found_item_id INT NOT NULL,
                        request_type VARCHAR(10) NOT NULL,
                        status VARCHAR(20) NOT NULL DEFAULT 'Pending',
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                            ON UPDATE CURRENT_TIMESTAMP,
                        UNIQUE KEY uq_handover_items (lost_item_id, found_item_id),
                        INDEX idx_handover_recipient
                            (recipient_user_id, status, created_at),
                        INDEX idx_handover_requester
                            (requester_user_id, created_at),
                        CONSTRAINT fk_handover_requester
                            FOREIGN KEY (requester_user_id) REFERENCES users(user_id)
                            ON DELETE CASCADE,
                        CONSTRAINT fk_handover_recipient
                            FOREIGN KEY (recipient_user_id) REFERENCES users(user_id)
                            ON DELETE CASCADE,
                        CONSTRAINT fk_handover_lost_item
                            FOREIGN KEY (lost_item_id) REFERENCES items(item_id)
                            ON DELETE CASCADE,
                        CONSTRAINT fk_handover_found_item
                            FOREIGN KEY (found_item_id) REFERENCES items(item_id)
                            ON DELETE CASCADE
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
        }
    }

    private static void createDatabase(String url) throws SQLException {
        String database = databaseName(url);
        String authority = url.substring("jdbc:mysql://".length(),
                url.indexOf('/', "jdbc:mysql://".length()));
        int queryIndex = url.indexOf('?');
        String options = queryIndex < 0 ? "" : url.substring(queryIndex);
        try (Connection connection = DriverManager.getConnection(
                "jdbc:mysql://" + authority + options,
                setting("SMARTFIND_DB_USER", "root"),
                setting("SMARTFIND_DB_PASSWORD", ""));
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE IF NOT EXISTS `" + database
                    + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        }
    }

    private static void ensureColumn(Connection connection, String table,
            String column, String definition) throws SQLException {
        try (java.sql.ResultSet columns = connection.getMetaData()
                .getColumns(connection.getCatalog(), null, table, column)) {
            if (columns.next()) {
                return;
            }
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE `" + table + "` ADD COLUMN `"
                    + column + "` " + definition);
        }
    }

    private static void ensureVarcharSize(Connection connection, String table,
            String column, int size) throws SQLException {
        String nullability;
        try (java.sql.ResultSet columns = connection.getMetaData()
                .getColumns(connection.getCatalog(), null, table, column)) {
            if (!columns.next()) {
                throw new SQLException("Required database column is missing: "
                        + table + "." + column);
            }
            nullability = "YES".equalsIgnoreCase(
                    columns.getString("IS_NULLABLE")) ? " NULL" : " NOT NULL";
            if ("VARCHAR".equalsIgnoreCase(columns.getString("TYPE_NAME"))
                    && columns.getInt("COLUMN_SIZE") >= size) {
                return;
            }
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE `" + table + "` MODIFY COLUMN `"
                    + column + "` VARCHAR(" + size + ")" + nullability);
        }
    }

    private static String databaseName(String url) throws SQLException {
        String prefix = "jdbc:mysql://";
        int pathStart = url.indexOf('/', prefix.length());
        int queryStart = url.indexOf('?');
        if (!url.startsWith(prefix) || pathStart < 0
                || (queryStart >= 0 && queryStart < pathStart)) {
            throw new SQLException(
                    "SMARTFIND_DB_URL must include a MySQL database name.");
        }
        int pathEnd = queryStart < 0 ? url.length() : queryStart;
        String name = url.substring(pathStart + 1, pathEnd);
        if (!name.matches("[A-Za-z0-9_]+")) {
            throw new SQLException(
                    "The database name in SMARTFIND_DB_URL is invalid.");
        }
        return name;
    }

    private static String setting(String name, String fallback) {
        String value = System.getenv(name);
        return value == null ? fallback : value;
    }
}
