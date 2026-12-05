import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class HandoverRequestService {
    private HandoverRequestService() {
    }

    public static long create(int requesterUserId, long lostItemId,
            long foundItemId) throws Exception {
        try (Connection connection = DBConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                Report lost = findReport(connection, lostItemId);
                Report found = findReport(connection, foundItemId);
                if (lost == null || found == null
                        || !"lost".equalsIgnoreCase(lost.type)
                        || !"found".equalsIgnoreCase(found.type)) {
                    throw new IllegalArgumentException(
                            "These reports are no longer available.");
                }
                if (!"Open".equalsIgnoreCase(lost.status)
                        || !"Open".equalsIgnoreCase(found.status)) {
                    throw new IllegalArgumentException(
                            "Handover requests are only available for open reports.");
                }

                boolean requesterOwnsLost = lost.userId == requesterUserId;
                boolean requesterOwnsFound = found.userId == requesterUserId;
                if (requesterOwnsLost == requesterOwnsFound) {
                    throw new IllegalArgumentException(
                            "You must own exactly one report in this match.");
                }

                int recipientUserId = requesterOwnsLost
                        ? found.userId : lost.userId;
                String requestType = requesterOwnsLost ? "CLAIM" : "OFFER";
                long requestId = findExistingRequest(connection, lostItemId,
                        foundItemId);
                if (requestId > 0) {
                    try (PreparedStatement update = connection.prepareStatement(
                            "UPDATE handover_requests SET requester_user_id = ?, "
                                    + "recipient_user_id = ?, request_type = ?, "
                                    + "status = 'Pending', created_at = CURRENT_TIMESTAMP "
                                    + "WHERE request_id = ? AND status = 'Declined'")) {
                        update.setInt(1, requesterUserId);
                        update.setInt(2, recipientUserId);
                        update.setString(3, requestType);
                        update.setLong(4, requestId);
                        if (update.executeUpdate() != 1) {
                            throw new IllegalArgumentException(
                                    "A handover request already exists for this match.");
                        }
                    }
                    connection.commit();
                    return requestId;
                }

                String query = "INSERT INTO handover_requests "
                        + "(requester_user_id, recipient_user_id, lost_item_id, "
                        + "found_item_id, request_type) VALUES (?, ?, ?, ?, ?)";
                try (PreparedStatement insert = connection.prepareStatement(
                        query, Statement.RETURN_GENERATED_KEYS)) {
                    insert.setInt(1, requesterUserId);
                    insert.setInt(2, recipientUserId);
                    insert.setLong(3, lostItemId);
                    insert.setLong(4, foundItemId);
                    insert.setString(5, requestType);
                    insert.executeUpdate();
                    try (ResultSet keys = insert.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new IllegalStateException(
                                    "The handover request was not saved.");
                        }
                        requestId = keys.getLong(1);
                    }
                }
                connection.commit();
                return requestId;
            } catch (Exception e) {
                connection.rollback();
                throw e;
            }
        }
    }

    public static List<Map<String, Object>> list(int userId) throws Exception {
        String query = "SELECT r.request_id, r.requester_user_id, "
                + "r.recipient_user_id, r.request_type, r.status, r.created_at, "
                + "requester.name AS requester_name, recipient.name AS recipient_name, "
                + "lost.item_name AS lost_item, found.item_name AS found_item, "
                + "found.location AS handover_location "
                + "FROM handover_requests r "
                + "JOIN users requester ON requester.user_id = r.requester_user_id "
                + "JOIN users recipient ON recipient.user_id = r.recipient_user_id "
                + "JOIN items lost ON lost.item_id = r.lost_item_id "
                + "JOIN items found ON found.item_id = r.found_item_id "
                + "WHERE r.requester_user_id = ? OR r.recipient_user_id = ? "
                + "ORDER BY r.created_at DESC, r.request_id DESC";
        List<Map<String, Object>> requests = new ArrayList<>();
        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setInt(1, userId);
            statement.setInt(2, userId);
            try (ResultSet results = statement.executeQuery()) {
                while (results.next()) {
                    Map<String, Object> request = new LinkedHashMap<>();
                    request.put("id", results.getLong("request_id"));
                    request.put("requesterName",
                            results.getString("requester_name"));
                    request.put("recipientName",
                            results.getString("recipient_name"));
                    request.put("lostItem", results.getString("lost_item"));
                    request.put("foundItem", results.getString("found_item"));
                    request.put("requestType",
                            results.getString("request_type"));
                    request.put("status", results.getString("status"));
                    request.put("incoming",
                            results.getInt("recipient_user_id") == userId);
                    request.put("handoverLocation",
                            "Campus Security Office");
                    Timestamp createdAt = results.getTimestamp("created_at");
                    request.put("createdAt",
                            createdAt == null ? "" : createdAt.toString());
                    requests.add(request);
                }
            }
        }
        return requests;
    }

    public static boolean decide(long requestId, int recipientUserId,
            String status) throws Exception {
        if (!"Accepted".equals(status) && !"Declined".equals(status)) {
            throw new IllegalArgumentException(
                    "Choose accept or decline for the handover request.");
        }
        try (Connection connection = DBConnection.getConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement lookup = connection.prepareStatement(
                    "SELECT lost_item_id, found_item_id "
                            + "FROM handover_requests "
                            + "WHERE request_id = ? AND recipient_user_id = ? "
                            + "AND status = 'Pending' FOR UPDATE")) {
                lookup.setLong(1, requestId);
                lookup.setInt(2, recipientUserId);
                long lostItemId;
                long foundItemId;
                try (ResultSet result = lookup.executeQuery()) {
                    if (!result.next()) {
                        connection.rollback();
                        return false;
                    }
                    lostItemId = result.getLong("lost_item_id");
                    foundItemId = result.getLong("found_item_id");
                }

                try (PreparedStatement update = connection.prepareStatement(
                        "UPDATE handover_requests SET status = ? "
                                + "WHERE request_id = ?")) {
                    update.setString(1, status);
                    update.setLong(2, requestId);
                    if (update.executeUpdate() != 1) {
                        connection.rollback();
                        return false;
                    }
                }

                if ("Accepted".equals(status)) {
                    try (PreparedStatement resolve = connection.prepareStatement(
                            "UPDATE items SET status = 'Resolved' "
                                    + "WHERE item_id IN (?, ?)")) {
                        resolve.setLong(1, lostItemId);
                        resolve.setLong(2, foundItemId);
                        if (resolve.executeUpdate() != 2) {
                            connection.rollback();
                            throw new IllegalStateException(
                                    "Both reports could not be resolved.");
                        }
                    }
                }
                connection.commit();
                return true;
            } catch (Exception e) {
                connection.rollback();
                throw e;
            }
        }
    }

    private static long findExistingRequest(Connection connection,
            long lostItemId, long foundItemId) throws Exception {
        String query = "SELECT request_id, status FROM handover_requests "
                + "WHERE lost_item_id = ? AND found_item_id = ? FOR UPDATE";
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setLong(1, lostItemId);
            statement.setLong(2, foundItemId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return 0;
                }
                if (!"Declined".equals(result.getString("status"))) {
                    throw new IllegalArgumentException(
                            "A handover request already exists for this match.");
                }
                return result.getLong("request_id");
            }
        }
    }

    private static Report findReport(Connection connection, long itemId)
            throws Exception {
        String query = "SELECT user_id, report_type, status FROM items "
                + "WHERE item_id = ?";
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setLong(1, itemId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return null;
                }
                return new Report(result.getInt("user_id"),
                        result.getString("report_type"),
                        result.getString("status"));
            }
        }
    }

    private static final class Report {
        private final int userId;
        private final String type;
        private final String status;

        private Report(int userId, String type, String status) {
            this.userId = userId;
            this.type = type;
            this.status = status;
        }
    }
}
