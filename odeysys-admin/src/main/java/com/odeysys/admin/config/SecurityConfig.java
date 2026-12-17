package com.odeysys.admin.config;

import com.odeysys.admin.auth.model.AdminSessionUser;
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
 * Admin security. Same model as the portal: the legacy HttpSession (JSESSIONID cookie + {@code LOGGEDIN_USER}) is
 * the authentication, created only by the login endpoints. Everything requires a logged-in admin user except the
 * paths legacy {@code SessionExpirationFilter} left public for the admin app.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class SecurityConfig {

    /** Public in legacy too: login, the OTP step and the password-recovery flows (ported later). */
    private static final String[] PUBLIC_PATHS = {
            "/Admin2/loginAction",
            "/Admin2/otp/**",
            "/Admin2/checkCredentials",
            "/Admin2/resetPassword",
            "/Admin2/resetPasswordDetails",
            "/Admin2/expirePassword",
            "/settings/password",
            "/actuator/health/**",
            "/error",
            // Swagger UI and the OpenAPI document; they exist only when SWAGGER_ENABLED=true (404 otherwise).
            "/swagger-ui.html",
            "/swagger-ui/**",
            "/v3/api-docs/**",
    };

    /** No username/password users; stops Spring Boot from creating a default user and logging its password. */
    @Bean
    UserDetailsService noUserDetailsService() {
        return new InMemoryUserDetailsManager();
    }

    @Bean
    SecurityFilterChain adminSecurity(HttpSecurity http, UserRepository userRepository, JsonMapper jsonMapper)
            throws Exception {
        http
                .cors(Customizer.withDefaults())
                // The frontend sends no CSRF token (legacy had no CSRF protection).
                .csrf(csrf -> csrf.disable())
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .requestCache(cache -> cache.disable())
                // The session is created by the login endpoints only; Spring Security never stores anything in it.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.NEVER))
                .securityContext(context -> context.securityContextRepository(
                        new RequestAttributeSecurityContextRepository()))
                .addFilterBefore(new SessionAuthenticationFilter(userRepository), AuthorizationFilter.class)
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new SessionExpiredEntryPoint(jsonMapper)))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .anyRequest().hasRole(AdminSessionUser.ROLE));
        return http.build();
    }
}
