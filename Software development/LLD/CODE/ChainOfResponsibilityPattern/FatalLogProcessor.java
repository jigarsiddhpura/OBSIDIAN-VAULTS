public class FatalLogProcessor extends LogProcessor {
    public FatalLogProcessor(LogLevel level, LogProcessor next) {
        super(level, next);
    }

    @Override
    protected void write(String message) {
        System.out.println("FATAL: " + message);
    }
}
