package io.github.adit12t.claims.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The client address of the current request. It uses the socket address only and ignores X-Forwarded-For,
 * which a client can forge. Behind a proxy, configure {@code server.forward-headers-strategy} deliberately.
 */
final class RequestAddress {

    private RequestAddress() {}

    static String current() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return of(attrs.getRequest());
        }
        return "unknown";
    }

    static String of(HttpServletRequest request) {
        return String.valueOf(request.getRemoteAddr());
    }
}
