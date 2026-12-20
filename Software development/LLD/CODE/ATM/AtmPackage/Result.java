package AtmPackage;

/** Outcome of every ATM operation. Replaces printing + exceptions as the error channel. */
public record Result(boolean success, String message) {
    public static Result ok(String message)   { return new Result(true, message); }
    public static Result fail(String message) { return new Result(false, message); }
}