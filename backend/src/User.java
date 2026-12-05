public class User {
    private int userId;
    private String name;
    private String rollNumber;
    private String email;
    private String password;

    public User(String name,String rollNumber,String email,String password){
        this(0, name, rollNumber, email, password);
    }

    public User(int userId, String name, String rollNumber, String email,
            String password) {
        this.userId = userId;
        this.name=name;
        this.rollNumber=rollNumber;
        this.email=email;
        this.password=password;
    }
    public int getUserId(){
        return userId;
    }
    public String getName(){
        return name;
    }
    public String getRollNumber(){
        return rollNumber;
    }
    public String getEmail(){
        return email;
    }
    public String getPassword(){
        return password;
    }
    
}
