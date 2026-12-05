public class TestPassword {
    public static void main(String[] args) throws Exception {

        String password = "pranathi123";

        String hashedPassword = PasswordUtil.hashPassword(password);

        System.out.println("Hashed Password: " + hashedPassword);

        boolean result = PasswordUtil.verifyPassword(
            "pranathi123", hashedPassword
        );

        System.out.println("Correct Password: " + result);

        boolean result2 = PasswordUtil.verifyPassword(
            "wrong123", hashedPassword
        );

        System.out.println("Wrong Password: " + result2);
    }
}