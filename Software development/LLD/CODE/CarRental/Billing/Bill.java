package Billing;

public class Bill {
    private int billId;
    private int reservationId;
    private double amount;
    private boolean isPaid;

    public Bill(int billId, int reservationId, double amount) {
        this.billId = billId;
        this.reservationId = reservationId;
        this.amount = amount;
        this.isPaid = false;
    }

    public int getBillId() {
        return billId;
    }

    public int getReservationId() {
        return reservationId;
    }

    public double getAmount() {
        return amount;
    }

    public boolean getIsPaid() {
        return isPaid;
    }
    public void setIsPaid(boolean isPaid) {
        this.isPaid = isPaid;
    }
}
