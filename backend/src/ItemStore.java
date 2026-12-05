import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ItemStore {
    private ItemStore() {
    }

    public static Creation create(int userId, Map<String, String> fields)
            throws Exception {
        String query = "INSERT INTO items "
                + "(user_id, report_type, item_name, category, description, "
                + "location, report_date, image_data) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection connection = DBConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                long itemId;
                try (PreparedStatement statement = connection.prepareStatement(
                        query, Statement.RETURN_GENERATED_KEYS)) {
                    statement.setInt(1, userId);
                    statement.setString(2, fields.get("type"));
                    statement.setString(3, fields.get("title"));
                    statement.setString(4, fields.get("category"));
                    statement.setString(5, fields.get("description"));
                    statement.setString(6, fields.get("location"));
                    statement.setDate(7, Date.valueOf(fields.get("date")));
                    statement.setString(8, fields.get("image"));
                    statement.executeUpdate();
                    try (ResultSet keys = statement.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new IllegalStateException(
                                    "The report was not saved.");
                        }
                        itemId = keys.getLong(1);
                    }
                }
                int matchCount = MatchNotificationService.createForNewReport(
                        connection, userId, itemId);
                connection.commit();
                return new Creation(itemId, matchCount);
            } catch (Exception e) {
                connection.rollback();
                throw e;
            }
        }
    }

    public static final class Creation {
        private final long itemId;
        private final int matchCount;

        private Creation(long itemId, int matchCount) {
            this.itemId = itemId;
            this.matchCount = matchCount;
        }

        public long getItemId() {
            return itemId;
        }

        public int getMatchCount() {
            return matchCount;
        }
    }

    public static List<Map<String, Object>> list(Integer userId)
            throws Exception {
        String query = "SELECT item_id, user_id, report_type, item_name, "
                + "category, description, location, report_date, image_data, "
                + "status FROM items"
                + (userId == null ? "" : " WHERE user_id = ?")
                + " ORDER BY created_at DESC, item_id DESC";
        List<Map<String, Object>> items = new ArrayList<>();
        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            if (userId != null) {
                statement.setInt(1, userId);
            }
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", result.getLong("item_id"));
                    item.put("userId", result.getInt("user_id"));
                    item.put("type", result.getString("report_type"));
                    item.put("title", result.getString("item_name"));
                    item.put("category", result.getString("category"));
                    item.put("desc", result.getString("description"));
                    item.put("location", result.getString("location"));
                    Date date = result.getDate("report_date");
                    item.put("date", date == null ? "" : date.toLocalDate().toString());
                    item.put("image", result.getString("image_data"));
                    item.put("status", result.getString("status"));
                    items.add(item);
                }
            }
        }
        return items;
    }

    public static boolean setStatus(long itemId, int userId, String status)
            throws Exception {
        String query = "UPDATE items SET status = ? WHERE item_id = ? AND user_id = ?";
        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setString(1, status);
            statement.setLong(2, itemId);
            statement.setInt(3, userId);
            return statement.executeUpdate() == 1;
        }
    }

    public static boolean delete(long itemId, int userId) throws Exception {
        String query = "DELETE FROM items WHERE item_id = ? AND user_id = ?";
        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setLong(1, itemId);
            statement.setInt(2, userId);
            return statement.executeUpdate() == 1;
        }
    }

    public static boolean validDate(String value) {
        try {
            LocalDate.parse(value);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
