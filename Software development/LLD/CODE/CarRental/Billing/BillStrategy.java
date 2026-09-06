package Billing;
import Reservation.Reservation;

public interface BillStrategy {
    public Bill generateBill(Reservation reservation);
}
