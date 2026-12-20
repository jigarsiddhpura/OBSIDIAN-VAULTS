package Record;

/** Identifies the account holder only. No PIN, no CVV, no balance: the bank owns those. */
public record Card(String cardNumber, String expiryDate) { }