package io.github.hoangluongtran0309.vietnam.zalo;

import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;

/**
 * An HTTP or Zalo API error. Credentials and raw response bodies are deliberately not retained.
 *
 * <p>This library never sends a request again by itself. Use {@link #isRetryable()} and {@link #isOutcomeUnknown()} to
 * decide whether to call again.
 */
public class ZaloApiException extends ZaloException {

    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    // TODO(v0.4): verify that -32 is the only code for an exceeded API limit, also for ZBS messages. Source: the error
    // code appendix of the Official Account API.
    private static final int API_LIMIT_EXCEEDED = -32;

    private final String operation;
    private final int httpStatus;
    private final Integer apiErrorCode;
    private final boolean sendsMessage;

    public ZaloApiException(String operation, int httpStatus, Integer apiErrorCode, String message) {
        this(operation, httpStatus, apiErrorCode, message, null);
    }

    protected ZaloApiException(String operation, int httpStatus, Integer apiErrorCode, String message,
                               Throwable cause) {
        this(operation, true, httpStatus, apiErrorCode, message, cause);
    }

    public ZaloApiException(String operation, String message, Throwable cause) {
        this(operation, 0, null, message, cause);
    }

    ZaloApiException(ZaloOperation operation, int httpStatus, Integer apiErrorCode, String message) {
        this(operation.description(), operation.sendsMessage(), httpStatus, apiErrorCode, message, null);
    }

    ZaloApiException(ZaloOperation operation, String message, Throwable cause) {
        this(operation.description(), operation.sendsMessage(), 0, null, message, cause);
    }

    private ZaloApiException(String operation, boolean sendsMessage, int httpStatus, Integer apiErrorCode,
                             String message, Throwable cause) {
        super(operation + " failed" + (apiErrorCode == null ? "" : " with Zalo error " + apiErrorCode)
                + ": " + safe(message), cause);
        this.operation = operation;
        this.sendsMessage = sendsMessage;
        this.httpStatus = httpStatus;
        this.apiErrorCode = apiErrorCode;
    }

    public String operation() { return operation; }
    public int httpStatus() { return httpStatus; }
    public Integer apiErrorCode() { return apiErrorCode; }

    /**
     * Returns whether Zalo may have carried out {@link #operation()} although the call failed: after a timeout, a lost
     * connection, an HTTP 5xx status or a response that cannot be read. A message may then have been sent.
     */
    public boolean isOutcomeUnknown() {
        if (httpStatus == 0) {
            return !isConnectFailure();
        }
        return httpStatus >= 500 || (httpStatus < 300 && apiErrorCode == null);
    }

    /**
     * Returns whether the same call may succeed later and cannot send a message twice.
     *
     * <p>This is the case when Zalo could not be reached or an API limit was exceeded. It is also the case when the
     * outcome of an OAuth request is unknown, because the message that needed the token was not sent. If Zalo did carry
     * out that OAuth request, calling again fails because tokens and authorization codes work only once.
     */
    public boolean isRetryable() {
        if (isOutcomeUnknown()) {
            return !sendsMessage;
        }
        return httpStatus == 0 || httpStatus == HTTP_TOO_MANY_REQUESTS
                || (apiErrorCode != null && apiErrorCode == API_LIMIT_EXCEEDED);
    }

    private boolean isConnectFailure() {
        return getCause() instanceof ConnectException || getCause() instanceof HttpConnectTimeoutException;
    }

    private static String safe(String message) {
        if (message == null || message.isBlank()) {
            return "no error details returned";
        }
        return message.length() > 300 ? message.substring(0, 300) : message;
    }
}
