public class User {
    public final int userId;
    public final String name;
    public final String drivingLicenseNumber;

    public User(int userId, String name, String drivingLicenseNumber) {
        this.userId = userId;
        this.name = name;
        this.drivingLicenseNumber = drivingLicenseNumber;
    }

    public int getUserId() {
        return userId;
    }

    public String getName() {
        return name;
    }

    public String getDrivingLicenseNumber() {
        return drivingLicenseNumber;
    }
}
