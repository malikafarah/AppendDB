package appenddb.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/** Everything except signing in and signing up needs a login. CSRF protection is on by default. */
@Configuration
class SecurityConfig {
    static final int MAX_FAILURES = 5;

    @Bean
    SecurityFilterChain security(HttpSecurity http, Attempts attempts,
            @Value("${GOOGLE_CLIENT_ID:}") String googleId,
            @Value("${GOOGLE_CLIENT_SECRET:}") String googleSecret) throws Exception {
        http
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/register", "/style.css", "/expiry.js", "/error").permitAll()
                        .anyRequest().authenticated())
                .formLogin(login -> login.loginPage("/login")
                        .successHandler((request, response, user) -> {
                            attempts.forget(guesser(request));
                            response.sendRedirect(request.getContextPath() + "/");
                        })
                        .failureHandler((request, response, error) -> {
                            attempts.add(guesser(request));
                            response.sendRedirect(request.getContextPath() + "/login?error");
                        })
                        .permitAll())
                .addFilterBefore(blockGuessing(attempts), UsernamePasswordAuthenticationFilter.class);

        // Google sign-in is offered only when its credentials are configured.
        if (!googleId.isBlank() && !googleSecret.isBlank()) {
            var google = CommonOAuth2Provider.GOOGLE.getBuilder("google")
                    .clientId(googleId.trim()).clientSecret(googleSecret.trim()).build();
            http.oauth2Login(login -> login
                    .clientRegistrationRepository(new InMemoryClientRegistrationRepository(google))
                    .loginPage("/login")
                    .defaultSuccessUrl("/", true)
                    .permitAll());
        }
        return http.build();
    }

    /**
     * Refuses a login once one address has failed too often for one username, before the password is
     * even checked. Counting both together means a stranger cannot lock you out of your own account.
     */
    private static OncePerRequestFilter blockGuessing(Attempts attempts) {
        var loginForm = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/login");
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                    FilterChain chain) throws ServletException, IOException {
                if (loginForm.matches(request)
                        && attempts.reached(guesser(request), MAX_FAILURES)) {
                    response.sendRedirect(request.getContextPath() + "/login?blocked");
                    return;
                }
                chain.doFilter(request, response);
            }
        };
    }

    private static String guesser(HttpServletRequest request) {
        String name = String.valueOf(request.getParameter("username")).toLowerCase(Locale.ROOT);
        return "login " + request.getRemoteAddr() + " " + name;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
