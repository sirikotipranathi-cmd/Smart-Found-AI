import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class MatchNotificationService {
    private static final int NOTIFICATION_THRESHOLD = 25;
    private static final Set<String> STOP_WORDS = Set.of(
            "the", "and", "for", "with", "near", "from", "this", "that",
            "was", "are", "has", "have", "item", "found", "lost");

    private MatchNotificationService() {
    }

    public static int createForNewReport(Connection connection, int userId,
            long itemId) throws Exception {
        MatchItem report = findItem(connection, itemId, userId);
        if (report == null) {
            throw new IllegalStateException("New report could not be loaded.");
        }

        String query = "SELECT item_id, user_id, report_type, item_name, "
                + "category, description, location, report_date FROM items "
                + "WHERE user_id <> ? AND LOWER(report_type) <> ? "
                + "AND status = 'Open'";
        String insert = "INSERT IGNORE INTO notifications "
                + "(recipient_user_id, item_id, matched_item_id, match_score) "
                + "VALUES (?, ?, ?, ?)";
        int matchCount = 0;
        try (PreparedStatement candidates = connection.prepareStatement(query);
             PreparedStatement notification = connection.prepareStatement(insert)) {
            candidates.setInt(1, userId);
            candidates.setString(2, report.type.toLowerCase());
            try (ResultSet results = candidates.executeQuery()) {
                while (results.next()) {
                    MatchItem candidate = readItem(results);
                    int score = score(report, candidate);
                    if (score < NOTIFICATION_THRESHOLD) {
                        continue;
                    }

                    notification.setInt(1, userId);
                    notification.setLong(2, report.id);
                    notification.setLong(3, candidate.id);
                    notification.setInt(4, score);
                    notification.addBatch();

                    notification.setInt(1, candidate.userId);
                    notification.setLong(2, candidate.id);
                    notification.setLong(3, report.id);
                    notification.setInt(4, score);
                    notification.addBatch();
                    matchCount++;
                }
            }
            notification.executeBatch();
        }
        return matchCount;
    }

    public static List<Map<String, Object>> list(int userId, boolean unreadOnly)
            throws Exception {
        String query = "SELECT n.notification_id, n.match_score, n.is_read, "
                + "n.created_at, own.item_name AS own_item, "
                + "matched.item_name AS matched_item, "
                + "matched.report_type AS matched_type, "
                + "matched.category AS matched_category, "
                + "matched.location AS matched_location "
                + "FROM notifications n "
                + "JOIN items own ON own.item_id = n.item_id "
                + "JOIN items matched ON matched.item_id = n.matched_item_id "
                + "WHERE n.recipient_user_id = ? "
                + "AND own.status = 'Open' "
                + "AND matched.status = 'Open' "
                + (unreadOnly ? "AND n.is_read = FALSE " : "")
                + "ORDER BY n.created_at DESC, n.notification_id DESC";
        List<Map<String, Object>> notifications = new ArrayList<>();
        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setInt(1, userId);
            try (ResultSet results = statement.executeQuery()) {
                while (results.next()) {
                    Map<String, Object> notification = new LinkedHashMap<>();
                    notification.put("id",
                            results.getLong("notification_id"));
                    notification.put("score",
                            results.getInt("match_score"));
                    notification.put("read", results.getBoolean("is_read"));
                    Timestamp createdAt = results.getTimestamp("created_at");
                    notification.put("createdAt",
                            createdAt == null ? "" : createdAt.toString());
                    notification.put("yourItem", results.getString("own_item"));
                    notification.put("matchedItem",
                            results.getString("matched_item"));
                    notification.put("matchedType",
                            results.getString("matched_type"));
                    notification.put("category",
                            results.getString("matched_category"));
                    notification.put("location",
                            results.getString("matched_location"));
                    notification.put("handoverLocation",
                            results.getString("matched_location"));
                    notifications.add(notification);
                }
            }
        }
        return notifications;
    }

    public static boolean markRead(int notificationId, int userId)
            throws Exception {
        String query = "UPDATE notifications SET is_read = TRUE "
                + "WHERE notification_id = ? AND recipient_user_id = ?";
        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setInt(1, notificationId);
            statement.setInt(2, userId);
            return statement.executeUpdate() == 1;
        }
    }

    private static MatchItem findItem(Connection connection, long itemId,
            int userId) throws Exception {
        String query = "SELECT item_id, user_id, report_type, item_name, "
                + "category, description, location, report_date "
                + "FROM items WHERE item_id = ? AND user_id = ?";
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setLong(1, itemId);
            statement.setInt(2, userId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? readItem(result) : null;
            }
        }
    }

    private static MatchItem readItem(ResultSet result) throws Exception {
        Date date = result.getDate("report_date");
        return new MatchItem(
                result.getLong("item_id"),
                result.getInt("user_id"),
                result.getString("report_type"),
                result.getString("item_name"),
                result.getString("category"),
                result.getString("description"),
                result.getString("location"),
                date.toLocalDate());
    }

    private static int score(MatchItem first, MatchItem second) {
        int score = 0;
        if (first.category.equalsIgnoreCase(second.category)) {
            score += 20;
        }

        Set<String> firstLocation = words(first.location);
        Set<String> secondLocation = words(second.location);
        if (first.location.equalsIgnoreCase(second.location)) {
            score += 25;
        } else if (intersects(firstLocation, secondLocation)) {
            score += 12;
        }

        score += jaccardScore(words(first.title), words(second.title), 30);
        score += jaccardScore(words(first.description),
                words(second.description), 20);
        long daysBetween = Math.abs(ChronoUnit.DAYS.between(
                first.date, second.date));
        score += (int) Math.max(0, 5 - Math.min(5, daysBetween));
        return Math.min(98, score);
    }

    private static int jaccardScore(Set<String> first, Set<String> second,
            int weight) {
        Set<String> union = new HashSet<>(first);
        union.addAll(second);
        if (union.isEmpty()) {
            return 0;
        }
        Set<String> intersection = new HashSet<>(first);
        intersection.retainAll(second);
        return (int) Math.round(weight * (double) intersection.size()
                / union.size());
    }

    private static boolean intersects(Set<String> first, Set<String> second) {
        for (String word : first) {
            if (second.contains(word)) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> words(String value) {
        String normalized = Normalizer.normalize(value == null ? "" : value,
                Normalizer.Form.NFKD).toLowerCase()
                .replaceAll("(?i)\\bear[\\s-]*pods?\\b", "earbud")
                .replaceAll("(?i)\\bear[\\s-]*buds?\\b", "earbud")
                .replaceAll("[^\\p{L}\\p{N}]+", " ");
        Set<String> words = new HashSet<>();
        for (String word : normalized.split("\\s+")) {
            if (word.length() > 2 && !STOP_WORDS.contains(word)) {
                words.add(word);
            }
        }
        return words;
    }

    private static final class MatchItem {
        private final long id;
        private final int userId;
        private final String type;
        private final String title;
        private final String category;
        private final String description;
        private final String location;
        private final java.time.LocalDate date;

        private MatchItem(long id, int userId, String type, String title,
                String category, String description, String location,
                java.time.LocalDate date) {
            this.id = id;
            this.userId = userId;
            this.type = type;
            this.title = title;
            this.category = category;
            this.description = description;
            this.location = location;
            this.date = date;
        }
    }
}
