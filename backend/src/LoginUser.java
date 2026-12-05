import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

public class LoginUser {
    public static boolean login(String email, String password) {
        return authenticate(email, password) != null;
    }

    public static User authenticate(String email, String password) {
        try {
            return authenticateOrThrow(email, password);
        } catch (Exception e) {
            System.err.println("Login failed: " + e.getMessage());
            return null;
        }
    }

    public static User authenticateOrThrow(String email, String password)
            throws Exception {
        String query = "SELECT user_id, name, roll_number, email, password "
                + "FROM users WHERE email = ?";

        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setString(1, email);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next() || !PasswordUtil.verifyPassword(password,
                        result.getString("password"))) {
                    return null;
                }
                return new User(result.getInt("user_id"),
                        result.getString("name"),
                        result.getString("roll_number"),
                        result.getString("email"), null);
            }
        }
    }
}
