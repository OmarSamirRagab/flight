package com.odeysys.common.config;

import com.odeysys.common.messaging.client.NdcMessagingProperties;
import com.odeysys.common.security.LoginAttemptProperties;
import com.odeysys.common.web.CorrelationIdFilter;
import com.odeysys.common.topup.client.FawryProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.UrlHandlerFilter;

import java.util.List;

/** Infrastructure beans every Odeysys app needs, whatever its controllers. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({WebProperties.class, LoginAttemptProperties.class, NdcMessagingProperties.class,
        FawryProperties.class})
public class CommonInfrastructureConfig {

    /** Same algorithm and strength (10) as the legacy bCryptPasswordEncoder bean, so existing hashes verify. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** Runs first, so the correlation id is in the MDC for everything else, security included. */
    @Bean
    FilterRegistrationBean<CorrelationIdFilter> correlationIdFilter(WebProperties properties) {
        FilterRegistrationBean<CorrelationIdFilter> registration =
                new FilterRegistrationBean<>(new CorrelationIdFilter(properties.correlationHeader()));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    /**
     * Spring 4.3 matched {@code /x/} to a {@code /x} mapping and the frontend relies on it (e.g.
     * {@code v2/auth/change-password/}); Spring 6+ does not. This strips the trailing slash before security and
     * MVC see the request, so both behave as before.
     */
    @Bean
    FilterRegistrationBean<UrlHandlerFilter> trailingSlashFilter() {
        FilterRegistrationBean<UrlHandlerFilter> registration = new FilterRegistrationBean<>(
                UrlHandlerFilter.trailingSlashHandler("/**").wrapRequest().build());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return registration;
    }

    /**
     * CORS as legacy {@code SessionExpirationFilter} set it: listed origins only, with cookies, and the same
     * methods and request headers.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(WebProperties properties) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(properties.allowedOrigins());
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        cors.setAllowedHeaders(List.of("Content-Type", "Authorization", "Idempotency-Key", "token", "FlightToken",
                properties.correlationHeader()));
        cors.setExposedHeaders(List.of(properties.correlationHeader()));
        cors.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        return source;
    }
}
