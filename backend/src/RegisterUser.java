import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

public class RegisterUser {
    public static boolean register(User user) {
        try {
            registerOrThrow(user);
            return true;
        } catch (Exception e) {
            System.err.println("Registration failed: " + e.getMessage());
            return false;
        }
    }

    public static void registerOrThrow(User user) throws Exception {
        String query = "INSERT INTO users (name, roll_number, email, password) "
                + "VALUES (?, ?, ?, ?)";

        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setString(1, user.getName());
            statement.setString(2, user.getRollNumber());
            statement.setString(3, user.getEmail());
            statement.setString(4, PasswordUtil.hashPassword(user.getPassword()));
            if (statement.executeUpdate() != 1) {
                throw new IllegalStateException("Account was not created.");
            }
        }
    }

    public static User findByEmail(String email) throws Exception {
        String query = "SELECT user_id, name, roll_number, email "
                + "FROM users WHERE email = ?";
        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setString(1, email);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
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
