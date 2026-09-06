package Payment;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import Billing.Bill;

public class UPIPaymentStrategy implements PaymentStrategy {
    private final AtomicInteger paymentIdGenerator = new AtomicInteger(70000);

    @Override
    public Payment processPayment(Bill bill) {
        int paymentId = paymentIdGenerator.getAndIncrement();
        // Implement UPI payment processing logic here
        bill.setIsPaid(true);
        return new Payment(paymentId, bill.getBillId(), PaymentMode.UPI, bill.getAmount(), LocalDate.now());
    }

}
