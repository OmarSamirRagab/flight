package com.odeysys.portal.config;

import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Entities and repositories live in both {@code com.odeysys.common} and {@code com.odeysys.portal}; they are found by
 * package scan (nothing to register by hand). Kept off the main class so web-slice tests start without JPA.
 */
@Configuration(proxyBeanMethods = false)
@EntityScan("com.odeysys")
@EnableJpaRepositories("com.odeysys")
public class JpaConfig {
}
