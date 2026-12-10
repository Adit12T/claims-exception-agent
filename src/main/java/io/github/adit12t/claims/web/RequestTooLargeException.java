package io.github.adit12t.claims.web;

/** Thrown when a request body is larger than the desk accepts. */
public class RequestTooLargeException extends RuntimeException {

    public RequestTooLargeException(long limit) {
        super("request body is larger than " + limit + " bytes");
    }
}
