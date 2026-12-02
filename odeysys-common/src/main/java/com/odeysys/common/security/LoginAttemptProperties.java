package com.odeysys.common.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.concurrent.TimeUnit;

/**
 * Login lockout settings; legacy {@code odeysys.loginattemp.maximumloginattemp}, {@code .locktime}, {@code .lockunit}.
 * No defaults on purpose: the values must be the ones each environment uses today.
 */
@ConfigurationProperties("odeysys.security.login-attempts")
public record LoginAttemptProperties(int maxAttempts, long lockTime, TimeUnit lockUnit) {
}
