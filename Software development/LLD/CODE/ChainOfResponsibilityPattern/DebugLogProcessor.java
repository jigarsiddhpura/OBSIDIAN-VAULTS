public class DebugLogProcessor extends LogProcessor {
    public DebugLogProcessor(LogLevel level, LogProcessor next) {
        super(level, next);
    }

    @Override
    protected void write(String message) {
        System.out.println("DEBUG: " + message);
    }
}
