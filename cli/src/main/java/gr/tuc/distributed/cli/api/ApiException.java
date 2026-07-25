package gr.tuc.distributed.cli.api;

/**
 * Thrown whenever an API call goes wrong — either the server returned an HTTP
 * error code (4xx/5xx) or the network call failed entirely.
 *
 * We extend RuntimeException so callers don't have to declare it in their
 * method signatures. The statusCode field lets callers handle specific HTTP
 * cases, like 409 (already in terminal state) differently from 500.
 * statusCode = 0 means a network/IO failure, not an HTTP error.
 */
public class ApiException extends RuntimeException {

    private final int statusCode;

    public ApiException(int statusCode, String message) {
        super(message);
        this.statusCode = statusCode;
    }

    public int getStatusCode() { return statusCode; }
}
