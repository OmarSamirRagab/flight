package com.odeysys.portal.config;

import com.odeysys.common.security.SessionAuthenticationFilter;
import com.odeysys.common.security.SessionExpiredEntryPoint;
import com.odeysys.common.user.repository.UserRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import tools.jackson.databind.json.JsonMapper;

/**
 * Portal security. Authentication is the legacy HttpSession (JSESSIONID cookie + {@code LOGGEDIN_USER}), so the
 * frontend does not change. Spring Security only reads it ({@link SessionAuthenticationFilter}); the login endpoint
 * creates the session. Everything requires a logged-in agent except the paths that legacy
 * {@code SessionExpirationFilter} left public.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class SecurityConfig {

    /** Public in legacy too: login/OTP/password flows, lookups for the registration form, login-page content. */
    private static final String[] PUBLIC_PATHS = {
            "/v2/auth/**",
            "/v2/country/**",
            "/v2/city/**",
            "/v2/state/**",
            "/v2/cms/**",
            "/v2/advertisement/login-promotions",
            "/settings/password",
            // Image source on the login page; FileController refuses non-image files to anonymous callers.
            "/downloadPortalFile",
            // Fawry server-to-server payment notification; trusted only after re-checking the status with Fawry.
            "/update-fawry-payment-status",
            "/actuator/health/**",
            "/error",
            // Swagger UI and the OpenAPI document; they exist only when SWAGGER_ENABLED=true (404 otherwise).
            "/swagger-ui.html",
            "/swagger-ui/**",
            "/v3/api-docs/**",
    };

    /**
     * No username/password users: agents log in through {@code /v2/auth/loginAction}. Declaring this stops Spring
     * Boot from creating a default user and printing its generated password in the log.
     */
    @Bean
    UserDetailsService noUserDetailsService() {
        return new InMemoryUserDetailsManager();
    }

    @Bean
    SecurityFilterChain portalSecurity(HttpSecurity http, UserRepository userRepository, JsonMapper jsonMapper)
            throws Exception {
        http
                .cors(Customizer.withDefaults())
                // The frontend sends no CSRF token (legacy had no CSRF protection); see README "Known gaps".
                .csrf(csrf -> csrf.disable())
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .requestCache(cache -> cache.disable())
                // The session is created by the login endpoint only; Spring Security never stores anything in it.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.NEVER))
                .securityContext(context -> context.securityContextRepository(
                        new RequestAttributeSecurityContextRepository()))
                .addFilterBefore(new SessionAuthenticationFilter(userRepository), AuthorizationFilter.class)
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new SessionExpiredEntryPoint(jsonMapper)))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .anyRequest().hasRole("AGENT"));
        return http.build();
    }
}
