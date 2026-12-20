package AtmPackage;
import Record.Card;

final class IdleState extends ATMState {
    @Override
    Result insertCard(ATM atm, Card card) {
        atm.startSession(card);
        atm.transitionTo(atm.states().hasCard());
        return Result.ok("Card accepted. Enter PIN.");
    }
}


// final on a class means nobody can subclass it. The concrete states are leaf classes, and the extension point is the abstract ATMState
// Why it matters here: the states are shared singletons that must stay stateless, and a subclass can quietly break that.