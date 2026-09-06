public class ErrorLogProcessor extends LogProcessor {
    public ErrorLogProcessor(LogLevel level, LogProcessor next) {
        super(level, next);
    }

    @Override
    protected void write(String message) {
        System.out.println("ERROR: " + message);
    }
}
