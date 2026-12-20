package AtmPackage;

/** Each state is created exactly once and shared: no allocation per transition. */
final class ATMStates {
    private final ATMState idle = new IdleState();
    private final ATMState hasCard = new HasCardState();
    private final ATMState selectOperation = new SelectOperationState();
    private final ATMState cashWithdrawal = new CashWithdrawalState();
    private final ATMState checkBalance = new CheckBalanceState();
    private final ATMState cardRetained = new CardRetainedState();

    ATMState idle()            { return idle; }
    ATMState hasCard()         { return hasCard; }
    ATMState selectOperation() { return selectOperation; }
    ATMState cashWithdrawal()  { return cashWithdrawal; }
    ATMState checkBalance()    { return checkBalance; }
    ATMState cardRetained()    { return cardRetained; }
}
