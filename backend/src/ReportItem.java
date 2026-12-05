import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Date;
public class ReportItem {
    public static boolean report(
            String email,
            String reportType,
            String itemName,
            String category,
            String description,
            String location,
            String reportDate) {

        String userQuery = "SELECT user_id FROM users WHERE email = ?";

        String insertQuery = """
                INSERT INTO items
                (user_id, report_type, item_name, category,
                 description, location, report_date)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection con = DBConnection.getConnection()) {

            int userId;

            try (PreparedStatement ps = con.prepareStatement(userQuery)) {
                ps.setString(1, email);

                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        System.out.println("User not found!");
                        return false;
                    }

                    userId = rs.getInt("user_id");
                }
            }

            try (PreparedStatement ps = con.prepareStatement(insertQuery)) {

                ps.setInt(1, userId);
                ps.setString(2, reportType);
                ps.setString(3, itemName);
                ps.setString(4, category);
                ps.setString(5, description);
                ps.setString(6, location);
                ps.setDate(7, Date.valueOf(reportDate));

                int rows = ps.executeUpdate();

                return rows > 0;
            }

        } catch (Exception e) {
            System.out.println("Error reporting item: " + e.getMessage());
            return false;
        }
    }
}