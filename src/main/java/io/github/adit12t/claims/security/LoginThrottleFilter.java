package io.github.adit12t.claims.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Answers 429 before the password is checked when the user name and address are locked, so a locked pair
 * cannot keep guessing. Runs before basic authentication.
 */
public class LoginThrottleFilter extends OncePerRequestFilter {

    private final LoginThrottle throttle;

    public LoginThrottleFilter(LoginThrottle throttle) {
        this.throttle = throttle;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String user = basicUser(request.getHeader("Authorization"));
        if (user != null) {
            long wait = throttle.retryAfterSeconds(user, RequestAddress.of(request));
            if (wait > 0) {
                response.setStatus(429);
                response.setHeader("Retry-After", Long.toString(wait));
                response.setContentType("application/json");
                response.getWriter().write("{\"error\":\"too many failed sign-ins; try again later\"}");
                return;
            }
        }
        chain.doFilter(request, response);
    }

    static String basicUser(String header) {
        if (header == null || header.length() < 7 || !header.regionMatches(true, 0, "Basic ", 0, 6)
                || header.length() > 1024) {
            return null;
        }
        try {
            String decoded = new String(Base64.getDecoder().decode(header.substring(6).trim()), StandardCharsets.UTF_8);
            int colon = decoded.indexOf(':');
            return colon > 0 ? decoded.substring(0, colon) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
