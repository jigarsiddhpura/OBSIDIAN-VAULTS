package Payment;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import Billing.Bill;

public class PaymentManager {
    private PaymentStrategy paymentStrategy;
    private final Map<Integer, Payment> payments = new ConcurrentHashMap<>();

    public PaymentManager(PaymentStrategy paymentStrategy) {
        this.paymentStrategy = paymentStrategy;
    }

    public Payment makePayment(Bill bill) {
        Payment payment = paymentStrategy.processPayment(bill);
        payments.put(payment.getPaymentId(), payment);
        return payment;
    }

    public void setPaymentStrategy(PaymentStrategy paymentStrategy) {
        this.paymentStrategy = paymentStrategy;
    }

}
