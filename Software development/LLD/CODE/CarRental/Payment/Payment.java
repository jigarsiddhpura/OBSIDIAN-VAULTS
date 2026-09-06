package Payment;

import java.time.LocalDate;

public class Payment {
    private final int paymentId;
    private final int billId;
    private final PaymentMode paymentMode;
    private final double amount;
    private final LocalDate paymentDate;
    
    public Payment(int paymentId, int billId, PaymentMode paymentMode, double amount, LocalDate paymentDate) {
        this.paymentId = paymentId;
        this.billId = billId;
        this.paymentMode = paymentMode;
        this.amount = amount;
        this.paymentDate = paymentDate;
    }

    public int getPaymentId() {
        return paymentId;
    }

    public int getBillId() {
        return billId;
    }

    public PaymentMode getPaymentMode() {
        return paymentMode;
    }

    public double getAmount() {
        return amount;
    }

    public LocalDate getPaymentDate() {
        return paymentDate;
    }
}
