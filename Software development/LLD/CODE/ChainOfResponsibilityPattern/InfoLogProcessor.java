public class InfoLogProcessor extends LogProcessor {
    public InfoLogProcessor(LogLevel level, LogProcessor next) {
        super(level, next);
    }

    @Override
    protected void write(String message) {
        System.out.println("INFO: " + message);
    }
}
