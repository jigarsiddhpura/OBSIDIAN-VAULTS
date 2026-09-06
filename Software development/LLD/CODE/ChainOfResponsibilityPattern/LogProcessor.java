public abstract class LogProcessor {
    protected LogLevel level;
    protected LogProcessor next;

    public LogProcessor(LogLevel level, LogProcessor next) {
        this.level = level;
        this.next = next;
    }

    public void logMessage(LogLevel level, String message) {
        if (this.level == level) {
            write(message);
        } else if (next != null) {
            next.logMessage(level, message);
        } else {
            System.out.println("No handler found for log level: " + level);
        }
    }

    protected abstract void write(String message);
}
