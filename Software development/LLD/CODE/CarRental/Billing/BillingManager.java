package Billing;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import Reservation.Reservation;

public class BillingManager {
    private BillStrategy strategy;
    private final Map<Integer, Bill> bills = new ConcurrentHashMap<>();

    public BillingManager(BillStrategy strategy) {
        this.strategy = strategy;
    }

    public Bill generateBill(Reservation reservation) {
        Bill bill = strategy.generateBill(reservation);
        bills.put(bill.getBillId(), bill);
        return bill;
    }

    public Optional<Bill> getBill(int billId) {
        return Optional.ofNullable(bills.get(billId));
    }

    public void setBillStrategy(BillStrategy strategy) {
        this.strategy = strategy;
    }
}
