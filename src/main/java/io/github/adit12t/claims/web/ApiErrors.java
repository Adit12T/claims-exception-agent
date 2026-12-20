package io.github.adit12t.claims.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;
import java.util.UUID;

/**
 * One error shape for the API. Validation messages are ours and safe to return; anything unexpected gets a
 * reference id and a generic message, and the details go to the log only (no stack traces to clients).
 */
@RestControllerAdvice
public class ApiErrors {

    private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

    @ExceptionHandler({IllegalArgumentException.class, NullPointerException.class})
    ResponseEntity<Map<String, String>> badRequest(RuntimeException e) {
        return ResponseEntity.badRequest().body(Map.of("error", String.valueOf(e.getMessage())));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<Map<String, String>> unreadable(Exception e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof RequestTooLargeException) {
                return tooLarge(e);
            }
        }
        // A domain record refused a value (negative amount, bad id, missing field): that message is ours.
        for (Throwable t = e.getCause(); t != null; t = t.getCause()) {
            if ((t instanceof IllegalArgumentException || t instanceof NullPointerException) && fromDomain(t)) {
                String message = t instanceof NullPointerException ? t.getMessage() + " is required" : t.getMessage();
                return ResponseEntity.badRequest().body(Map.of("error", clean(message)));
            }
        }
        return ResponseEntity.badRequest().body(Map.of("error", "request body or parameter is not valid"));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<Map<String, String>> mediaType(Exception e) {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE).body(Map.of("error", "unsupported content type"));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<Map<String, String>> method(Exception e) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(Map.of("error", "method not allowed"));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<Map<String, String>> notFound(Exception e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "not found"));
    }

    @ExceptionHandler(RequestTooLargeException.class)
    ResponseEntity<Map<String, String>> tooLarge(Exception e) {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(Map.of("error", "request body is too large"));
    }

    /** Thrown by a constructor in the domain package (Objects.requireNonNull is one frame below it). */
    private static boolean fromDomain(Throwable t) {
        StackTraceElement[] frames = t.getStackTrace();
        for (int i = 0; i < Math.min(3, frames.length); i++) {
            if (frames[i].getClassName().startsWith("io.github.adit12t.claims.domain.")) {
                return t.getMessage() != null;
            }
        }
        return false;
    }

    static String clean(String s) {
        if (s == null) {
            return "";
        }
        String oneLine = s.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]", "_");
        return oneLine.length() > 300 ? oneLine.substring(0, 300) : oneLine;
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, String>> unexpected(Exception e) {
        String ref = UUID.randomUUID().toString();
        // Type and a cleaned message only: request data can reach an exception message, and CR/LF in it
        // could forge log lines. The reference id ties the client's error to this line.
        log.error("unexpected error ref={} type={} message={}", ref, e.getClass().getName(), clean(e.getMessage()));
        return ResponseEntity.internalServerError().body(Map.of("error", "internal error", "ref", ref));
    }
}
