package com.earthpulse.api.cricket.exception;

/**
 * Exception thrown when a cricket provider request fails
 * (non-2xx response or transport error).
 * Carries the provider name and the endpoint that was called.
 */
public class CricketProviderException extends RuntimeException {

    private final String providerName;
    private final String endpoint;
    private final int httpStatus;

    public CricketProviderException(String message) {
        this(message, null, null, 502, null);
    }

    public CricketProviderException(String message, Throwable cause) {
        this(message, null, null, 502, cause);
    }

    public CricketProviderException(String message, String endpoint, int httpStatus) {
        this(message, null, endpoint, httpStatus, null);
    }

    public CricketProviderException(String message, String providerName, String endpoint, int httpStatus) {
        this(message, providerName, endpoint, httpStatus, null);
    }

    public CricketProviderException(String message, String providerName, String endpoint, int httpStatus, Throwable cause) {
        super(message, cause);
        this.providerName = providerName;
        this.endpoint = endpoint;
        this.httpStatus = httpStatus;
    }

    public String getProviderName() {
        return providerName;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public int getHttpStatus() {
        return httpStatus;
    }
}
