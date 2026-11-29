package io.github.adit12t.claims.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

/**
 * HTTP basic with three demo users. Passwords come only from the environment and have no defaults, so the
 * app does not start without them. {@code lead} has both roles, to show that a role alone cannot approve
 * one's own case.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return http
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.POST, "/cases").hasRole("ANALYST")
                        .requestMatchers(HttpMethod.POST, "/cases/*/approve", "/cases/*/reject").hasRole("APPROVER")
                        .anyRequest().authenticated())
                .httpBasic(Customizer.withDefaults())
                // Stateless API with credentials on every request and no cookies, so CSRF tokens add nothing.
                .csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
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
        return new InMemoryUserDetailsManager(
                User.withUsername("analyst").password(encoder.encode(analyst)).roles("ANALYST").build(),
                User.withUsername("approver").password(encoder.encode(approver)).roles("APPROVER").build(),
                User.withUsername("lead").password(encoder.encode(lead)).roles("ANALYST", "APPROVER").build());
    }
}
