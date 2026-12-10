package com.earthpulse.api.ingestion;

public class IngestionException extends RuntimeException {

    private final int retryCount;
    private final int timeoutCount;

    public IngestionException(String message) {
        this(message, null, 0, 0);
    }

    public IngestionException(String message, Throwable cause) {
        this(message, cause, 0, 0);
    }

    public IngestionException(String message, Throwable cause, int retryCount, int timeoutCount) {
        super(message, cause);
        this.retryCount = retryCount;
        this.timeoutCount = timeoutCount;
    }

    public int getRetryCount() {
        return retryCount;
    }

    public int getTimeoutCount() {
        return timeoutCount;
    }
}
