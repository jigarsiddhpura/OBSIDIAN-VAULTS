
import java.util.List;
import java.util.Map;

import AtmPackage.ATM;
import AtmPackage.Result;
import Bank.InMemoryBankGateway;
import Dispense.CashInventory;
import Dispense.ChainDispenseStrategy;
import Enum.TransactionType;
import Record.Card;

/** Composition root: the ONLY place that knows concrete types. */
public final class Main {
    public static void main(String[] args) {
        InMemoryBankGateway bank = new InMemoryBankGateway();
        bank.openAccount("4111-0001", "112211", 3000);

        CashInventory inventory = new CashInventory(Map.of(2000, 1, 500, 2, 100, 5));   // 3500
        ATM atm = new ATM(inventory, bank, new ChainDispenseStrategy(List.of(2000, 500, 100)));
        Card card = new Card("4111-0001", "12/29");

        System.out.println("== Session 1: retry PIN, bad amounts, then success ==");
        show("insertCard", atm.insertCard(card), atm);
        show("wrong PIN", atm.authenticatePin("000000"), atm);
        show("correct PIN", atm.authenticatePin("112211"), atm);
        show("select withdraw", atm.selectOperation(TransactionType.WITHDRAW), atm);
        show("withdraw 150", atm.withdraw(150), atm);        // not a multiple of 100
        show("withdraw 1700", atm.withdraw(1700), atm);      // passes both balances, but these notes cannot make 1700
        System.out.println("   cash still " + atm.cashAvailable() + ", account " + bank.getBalance("4111-0001").orElseThrow());
        show("withdraw 2700", atm.withdraw(2700), atm);
        System.out.println("   cash now " + atm.cashAvailable() + ", account " + bank.getBalance("4111-0001").orElseThrow());

        System.out.println("== Session 2: three wrong PINs retain the card ==");
        show("insertCard", atm.insertCard(card), atm);
        show("wrong PIN 1", atm.authenticatePin("1"), atm);
        show("wrong PIN 2", atm.authenticatePin("2"), atm);
        show("wrong PIN 3", atm.authenticatePin("3"), atm);
        show("insertCard", atm.insertCard(card), atm);       // rejected: terminal state
        show("staff reset", atm.reset(), atm);
    }

    private static void show(String step, Result r, ATM atm) {
        System.out.printf("%-16s -> %-4s %-62s [state=%s]%n",
            step, r.success() ? "OK" : "FAIL", r.message(), atm.currentStateName());
    }
}