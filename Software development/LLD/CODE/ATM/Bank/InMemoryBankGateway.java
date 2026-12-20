package Bank;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Demo/test double. A real bank stores salted PIN hashes (HSM) and a DB-backed ledger. */
public final class InMemoryBankGateway implements BankGateway {
    private record Account(String pin, AtomicInteger balance) { }

    private final Map<String, Account> accounts = new ConcurrentHashMap<>();
    private final Set<String> blocked = ConcurrentHashMap.newKeySet();

    public void openAccount(String cardNumber, String pin, int openingBalance) {
        accounts.put(cardNumber, new Account(pin, new AtomicInteger(openingBalance)));
    }

    @Override
    public boolean verifyPin(String cardNumber, String pin) {
        Account account = accounts.get(cardNumber);
        if (account == null || blocked.contains(cardNumber) || pin == null) return false;
        // constant-time comparison: no timing side channel
        return MessageDigest.isEqual(account.pin().getBytes(StandardCharsets.UTF_8), pin.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public Optional<Integer> getBalance(String cardNumber) {
        return Optional.ofNullable(accounts.get(cardNumber))
                       .filter(a -> !blocked.contains(cardNumber))
                       .map(a -> a.balance().get());
    }

    @Override
    public boolean debit(String cardNumber, int amount) {
        Account account = accounts.get(cardNumber);
        if (account == null || blocked.contains(cardNumber) || amount <= 0) return false;
        AtomicInteger balance = account.balance();
        int current;
        do {                                           // compare-and-set loop = atomic check-then-act
            current = balance.get();
            if (current < amount) return false;
        } while (!balance.compareAndSet(current, current - amount));
        return true;
    }

    @Override
    public void credit(String cardNumber, int amount) {
        Account account = accounts.get(cardNumber);
        if (account != null) account.balance().addAndGet(amount);
    }

    @Override
    public void blockCard(String cardNumber) { blocked.add(cardNumber); }
}