package Payment;

import Billing.Bill;

public interface PaymentStrategy {
    Payment processPayment(Bill bill);
}
