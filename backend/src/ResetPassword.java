import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.Arrays;
import java.util.Locale;

public final class ResetPassword {
    private ResetPassword() {
    }

    public static boolean reset(String email, String currentPassword,
            String newPassword) throws Exception {
        if (email == null || email.isBlank()
                || currentPassword == null || currentPassword.isBlank()
                || newPassword == null || newPassword.isBlank()) {
            throw new IllegalArgumentException(
                    "Email, current password, and new password are required.");
        }
        if (newPassword.length() < 6) {
            throw new IllegalArgumentException(
                    "New password must contain at least 6 characters.");
        }

        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        User user = LoginUser.authenticateOrThrow(
                normalizedEmail, currentPassword);
        if (user == null) {
            throw new SecurityException(
                    "The email or current password is incorrect.");
        }

        String query = "UPDATE users SET password = ? WHERE email = ?";
        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setString(1, PasswordUtil.hashPassword(newPassword));
            statement.setString(2, normalizedEmail);
            if (statement.executeUpdate() != 1) {
                throw new IllegalStateException(
                        "Password could not be updated.");
            }
        }
        return true;
    }

    public static void main(String[] args) {
        String email = System.getenv("SMARTFIND_RESET_EMAIL");
        String enteredPassword = System.getenv("SMARTFIND_RESET_PASSWORD");
        String enteredConfirmation =
                System.getenv("SMARTFIND_RESET_CONFIRMATION");
        if (email == null || email.isBlank()
                || enteredPassword == null || enteredConfirmation == null) {
            System.err.println("Reset input was not provided securely.");
            System.exit(1);
        }

        char[] password = enteredPassword.toCharArray();
        char[] confirmation = enteredConfirmation.toCharArray();
        int exitCode = 0;
        try {
            if (password.length < 6) {
                throw new IllegalArgumentException(
                        "Password must contain at least 6 characters.");
            }
            if (!Arrays.equals(password, confirmation)) {
                throw new IllegalArgumentException("Passwords do not match.");
            }

            String query = "UPDATE users SET password = ? "
                    + "WHERE email = ?";
            try (Connection connection = DBConnection.getConnection();
                 PreparedStatement statement = connection.prepareStatement(query)) {
                statement.setString(1,
                        PasswordUtil.hashPassword(new String(password)));
                statement.setString(2, email.trim().toLowerCase(Locale.ROOT));
                if (statement.executeUpdate() != 1) {
                    throw new IllegalArgumentException(
                            "No account exists with that email address.");
                }
            }
            System.out.println(
                    "Password reset successfully. You can now sign in.");
        } catch (IllegalArgumentException e) {
            System.err.println("Password reset failed: " + e.getMessage());
            exitCode = 1;
        } catch (Exception e) {
            System.err.println("Password reset failed: " + e.getMessage());
            exitCode = 1;
        } finally {
            Arrays.fill(password, '\0');
            Arrays.fill(confirmation, '\0');
        }
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }
}
