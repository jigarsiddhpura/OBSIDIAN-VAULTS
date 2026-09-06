package Billing;
import java.util.concurrent.atomic.AtomicInteger;

import Reservation.Reservation;
import Vehicle.Vehicle;
import Vehicle.VehicleInventoryManager;

public class DailyBillingStrategy implements BillStrategy {
    VehicleInventoryManager inventory;
    private final AtomicInteger billIdGenerator = new AtomicInteger(50000);

    public DailyBillingStrategy(VehicleInventoryManager inventory) {
        this.inventory = inventory;
    }

    @Override 
    public Bill generateBill(Reservation reservation) {
        int billId = billIdGenerator.getAndIncrement();
        int vehicleId = reservation.getVehicleId();

        int days = reservation.getFrom().until(reservation.getTo()).getDays() + 1; // inclusive of both from and to dates

        Vehicle vehicle = inventory.getVehicle(vehicleId).get();
        double amount = vehicle.getRentalCost() * days;

        return new Bill(billId, reservation.getReservationId(), amount);
    }

}
