import java.time.LocalDate;
import java.util.List;

import Billing.Bill;
import Billing.BillStrategy;
import Billing.BillingManager;
import Billing.DailyBillingStrategy;
import Payment.Payment;
import Payment.PaymentManager;
import Payment.PaymentStrategy;
import Payment.UPIPaymentStrategy;
import Reservation.Reservation;
import Reservation.ReservationManager;
import Reservation.ReservationType;
import Vehicle.Vehicle;
import Vehicle.VehicleInventoryManager;
import Vehicle.VehicleType;

public class Store {
    private final int storeId;
    private final Location location;

    private final VehicleInventoryManager inventory;
    private final ReservationManager reservationManager;
    private final BillingManager billingManager;
    private final PaymentManager paymentManager;

    public Store(int storeId, Location location) {
        this.storeId = storeId;
        this.location = location;

        this.inventory = new VehicleInventoryManager();
        this.reservationManager = new ReservationManager(inventory);
        this.billingManager = new BillingManager(new DailyBillingStrategy(inventory));
        this.paymentManager = new PaymentManager(new UPIPaymentStrategy());
    }

    public int getStoreId() {
        return storeId;
    }

    public VehicleInventoryManager getInventory() {
        return inventory;
    }

    // ----------------------- SEARCH VEHICLES -----------------------
    public List<Vehicle> getAvailableVehicles(VehicleType type, LocalDate from, LocalDate to) {
        return inventory.getAvailableVehicle(type, from, to);
    }

    // ----------------------- RESERVATION -----------------------
    public Reservation createReservation(int vehicleId, int userId, LocalDate from, LocalDate to, ReservationType reservationType) throws Exception {
        return reservationManager.createReservation(vehicleId, userId, from, to, reservationType);
    }

    public void cancelReservation(int reservationId) throws Exception {
        reservationManager.cancelReservation(reservationId);
    }

    public void startTrip(int reservationId) throws Exception {
        reservationManager.startTrip(reservationId);
    }

    public void completeTrip(int reservationId) throws Exception {
        reservationManager.completeTrip(reservationId);
    }

    // ----------------------- BILLING & PAYMENT -----------------------
    public Bill generateBill(int reservationId, BillStrategy strategy) throws Exception {
        Reservation reservation = reservationManager.findById(reservationId)
                .orElseThrow(() -> new Exception("Reservation not found"));

        billingManager.setBillStrategy(strategy);
        return billingManager.generateBill(reservation);
    }

    public Payment processPayment(Bill bill, PaymentStrategy strategy) throws Exception {
        paymentManager.setPaymentStrategy(strategy);
        Payment payment = paymentManager.makePayment(bill);

        if (!bill.getIsPaid()) {
            throw new Exception("Payment failed for bill ID: " + bill.getBillId());
        }

        // NOW we can safely remove the reservation from the repo
        reservationManager.remove(bill.getReservationId());
        return payment;
    }


}
