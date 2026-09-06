public class Main {
    public static void main(String[] args) {
        LogProcessor fatalLogger = new FatalLogProcessor(LogLevel.FATAL, null);
        LogProcessor errorLogger = new ErrorLogProcessor(LogLevel.ERROR, fatalLogger);
        LogProcessor infoLogger = new InfoLogProcessor(LogLevel.INFO, errorLogger);
        LogProcessor logger = new DebugLogProcessor(LogLevel.DEBUG, infoLogger);

        logger.logMessage(LogLevel.INFO, "Info message");
        logger.logMessage(LogLevel.FATAL, "Fatal message");
    }
}
