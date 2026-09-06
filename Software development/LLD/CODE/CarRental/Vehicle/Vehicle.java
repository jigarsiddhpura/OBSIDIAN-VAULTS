package Vehicle;

public class Vehicle {
    private final int vehicleId;
    private final String vehicleNumber;
    private final VehicleType vehicleType;
    private volatile VehicleStatus vehicleStatus;
    private double rentalCost;

    /* we can add more properties like below if required
        private String companyName;
        private String modelName;
        private int kmDriven;
        private int average;
        private int cc;
        private int noOfSeat;
    */

    public Vehicle(int vehicleId, String vehicleNumber, VehicleType vehicleType, double rentalCost) {
        this.vehicleId = vehicleId;
        this.vehicleNumber = vehicleNumber;
        this.vehicleType = vehicleType;
        this.rentalCost = rentalCost;
        this.vehicleStatus = VehicleStatus.AVAILABLE; // Default status
    }

    // getters and setters
    public int getVehicleId() {
        return vehicleId;
    }

    public String getVehicleNumber() {
        return vehicleNumber;
    }

    public VehicleType getVehicleType() {
        return vehicleType;
    }

    public VehicleStatus getVehicleStatus() {
        return vehicleStatus;
    }

    public double getRentalCost() {
        return rentalCost;
    }

    public void setVehicleStatus(VehicleStatus vehicleStatus) {
        this.vehicleStatus = vehicleStatus;
    }

}
