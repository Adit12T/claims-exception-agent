package io.github.adit12t.claims.config;

import io.github.adit12t.claims.security.BodySizeLimitFilter;
import io.github.adit12t.claims.security.LoginThrottle;
import io.github.adit12t.claims.security.LoginThrottleFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.header.writers.StaticHeadersWriter;

import java.time.Clock;
import java.time.Duration;

/**
 * HTTP basic with three demo users. Passwords come only from the environment and have no defaults, so the
 * app does not start without them. {@code lead} has both roles, to show that a role alone cannot approve
 * one's own case.
 *
 * <p>Hardening (see SECURITY.md):
 * <ul>
 *   <li>No {@code WWW-Authenticate} challenge, so browsers never cache basic credentials. The desk UI sends the
 *       header itself, from memory. With no ambient credentials, a cross-site request carries no identity,
 *       which is why CSRF tokens are not needed.</li>
 *   <li>Strict Content Security Policy: scripts and styles only from this origin, no inline code, no framing.</li>
 *   <li>Brute-force throttle per user name and address, and a cap on request body size.</li>
 *   <li>Least privilege: the MCP endpoint and all reads need a signed-in user; writes need a named role.</li>
 * </ul>
 */
@Configuration
public class SecurityConfig {

    static final String CSP = "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; "
            + "connect-src 'self'; font-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";

    @Bean
    SecurityFilterChain api(HttpSecurity http, LoginThrottle throttle,
                            @Value("${claims.max-body-bytes:524288}") long maxBody) throws Exception {
        return http
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.GET, "/", "/index.html", "/desk.css", "/desk.js", "/favicon.svg",
                                "/samples/*.x12", "/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/cases", "/intake/x12", "/intake/x12/jobs").hasRole("ANALYST")
                        .requestMatchers(HttpMethod.POST, "/cases/*/approve", "/cases/*/reject").hasRole("APPROVER")
                        .requestMatchers("/actuator/prometheus").hasRole("APPROVER")
                        .anyRequest().authenticated())
                .httpBasic(b -> b.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                // Stateless API, credentials in a header on every request, no cookies and no browser-cached
                // credentials (no challenge): a forged cross-site request has nothing to ride on.
                .csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(h -> h
                        .contentSecurityPolicy(c -> c.policyDirectives(CSP))
                        .referrerPolicy(r -> r.policy(ReferrerPolicy.NO_REFERRER))
                        .frameOptions(f -> f.deny())
                        .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy",
                                "camera=(), microphone=(), geolocation=(), payment=()"))
                        .addHeaderWriter(new StaticHeadersWriter("Cross-Origin-Opener-Policy", "same-origin"))
                        .addHeaderWriter(new StaticHeadersWriter("Cross-Origin-Resource-Policy", "same-origin")))
                .addFilterBefore(new BodySizeLimitFilter(maxBody), BasicAuthenticationFilter.class)
                .addFilterBefore(new LoginThrottleFilter(throttle), BasicAuthenticationFilter.class)
                .build();
    }

    @Bean
    LoginThrottle loginThrottle(Clock clock,
                                @Value("${claims.login.max-failures:5}") int maxFailures,
                                @Value("${claims.login.lock-minutes:5}") long lockMinutes) {
        return new LoginThrottle(maxFailures, Duration.ofMinutes(lockMinutes), Duration.ofMinutes(lockMinutes), clock);
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    UserDetailsService users(PasswordEncoder encoder,
                             @Value("${claims.users.analyst-password}") String analyst,
                             @Value("${claims.users.approver-password}") String approver,
                             @Value("${claims.users.lead-password}") String lead) {
        for (String p : new String[]{analyst, approver, lead}) {
            if (p == null || p.length() < 12) {
                throw new IllegalStateException("each CLAIMS_USERS_*_PASSWORD must be at least 12 characters");
            }
        }
        return new InMemoryUserDetailsManager(
                User.withUsername("analyst").password(encoder.encode(analyst)).roles("ANALYST").build(),
                User.withUsername("approver").password(encoder.encode(approver)).roles("APPROVER").build(),
                User.withUsername("lead").password(encoder.encode(lead)).roles("ANALYST", "APPROVER").build());
    }
}
