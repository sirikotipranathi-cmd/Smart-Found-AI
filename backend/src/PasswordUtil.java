import java.security.SecureRandom;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.SecretKeyFactory;
import java.util.Base64;

public class PasswordUtil {

    public static String hashPassword(String password)
            throws Exception {

        byte[] salt = new byte[16];

        SecureRandom random = new SecureRandom();
        random.nextBytes(salt);

        PBEKeySpec spec = new PBEKeySpec(
            password.toCharArray(),
            salt,
            210000,
            256
        );

        SecretKeyFactory factory =
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");

        byte[] hash = factory.generateSecret(spec).getEncoded();

        spec.clearPassword();

        return Base64.getEncoder().encodeToString(salt)
                + ":"
                + Base64.getEncoder().encodeToString(hash);
    }
    
    public static boolean verifyPassword(String password, String storedPassword)
        throws Exception {
            if (password == null || storedPassword == null
                    || !storedPassword.contains(":")) {
                return false;
            }
            String[] parts = storedPassword.split(":", -1);
            if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty()) {
                return false;
            }
            byte[] salt = Base64.getDecoder().decode(parts[0]);
            byte[] OriginalHash = Base64.getDecoder().decode(parts[1]);
            PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),salt,210000,256);
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] newHash = factory.generateSecret(spec).getEncoded();
            spec.clearPassword();
            return java.security.MessageDigest.isEqual(OriginalHash, newHash);
        }
}