package dev.toluwalase.jobapp.security;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Spring Security configuration.
 * <ul>
 *   <li>Session-based form login at {@code /signin} (username or email), logout via POST {@code /signout}.</li>
 *   <li>Everything except the auth pages, health check and (dev-only) H2 console requires a signed-in user.</li>
 *   <li>Marketplace scrape triggers are restricted to {@code ROLE_ADMIN}.</li>
 *   <li>CSRF protection is on for every state-changing request, including {@code /api/**}.</li>
 *   <li>Unauthenticated {@code /api/**} calls get 401 instead of a redirect to the sign-in page.</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final boolean h2ConsoleEnabled;

    public SecurityConfig(@Value("${spring.h2.console.enabled:false}") boolean h2ConsoleEnabled) {
        this.h2ConsoleEnabled = h2ConsoleEnabled;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   SecurityContextRepository securityContextRepository) throws Exception {
        RequestMatcher apiRequests = PathPatternRequestMatcher.withDefaults().matcher("/api/**");
        AuthenticationEntryPoint apiEntryPoint = new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED);
        AuthenticationEntryPoint pageEntryPoint = new LoginUrlAuthenticationEntryPoint("/signin");

        http
            .authorizeHttpRequests(auth -> {
                auth.requestMatchers("/", "/signin", "/login", "/signup", "/register", "/error",
                        "/actuator/health", "/actuator/health/**", "/favicon.ico").permitAll();
                if (h2ConsoleEnabled) {
                    auth.requestMatchers("/h2-console/**").permitAll();
                }
                auth.requestMatchers(HttpMethod.POST, "/jobs/scrape", "/api/v1/jobs/scrape").hasRole("ADMIN");
                auth.anyRequest().authenticated();
            })
            .formLogin(form -> form
                .loginPage("/signin")
                .loginProcessingUrl("/signin")
                .usernameParameter("username")
                .passwordParameter("password")
                .defaultSuccessUrl("/dashboard")
                .failureUrl("/signin?error"))
            .logout(logout -> logout
                .logoutUrl("/signout")
                .logoutSuccessUrl("/signin?logout"))
            // Explicit routing: API clients get a 401, everything else is sent to the sign-in
            // page (regardless of the Accept header the client happens to send).
            .exceptionHandling(ex -> ex.authenticationEntryPoint((request, response, authException) ->
                (apiRequests.matches(request) ? apiEntryPoint : pageEntryPoint)
                        .commence(request, response, authException)))
            .securityContext(ctx -> ctx.securityContextRepository(securityContextRepository))
            .addFilterAfter(new EagerCsrfTokenFilter(), CsrfFilter.class);

        if (h2ConsoleEnabled) {
            http.csrf(csrf -> csrf.ignoringRequestMatchers(
                    PathPatternRequestMatcher.withDefaults().matcher("/h2-console/**")))
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()));
        }
        return http.build();
    }

    /**
     * Stores the security context in the HTTP session so programmatic sign-in after
     * registration persists across requests.
     */
    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new DelegatingSecurityContextRepository(
                new RequestAttributeSecurityContextRepository(),
                new HttpSessionSecurityContextRepository());
    }

    /**
     * bcrypt for all new hashes; un-prefixed v1 PBKDF2 hashes still verify and are
     * flagged for upgrade, which Spring Security applies on the next successful sign-in.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        DelegatingPasswordEncoder encoder = new DelegatingPasswordEncoder(
                "bcrypt", Map.of("bcrypt", new BCryptPasswordEncoder()));
        encoder.setDefaultPasswordEncoderForMatches(new LegacyPbkdf2PasswordEncoder());
        return encoder;
    }
}
