package com.odeysys.admin.config;

import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Entities and repositories live in {@code com.odeysys.common} and {@code com.odeysys.admin}; they are found by
 * package scan. Kept off the main class so web-slice tests start without JPA.
 */
@Configuration(proxyBeanMethods = false)
@EntityScan("com.odeysys")
@EnableJpaRepositories("com.odeysys")
public class JpaConfig {
}
