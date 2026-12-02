package com.odeysys.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * @param allowedOrigins     frontend origins allowed to call the API with cookies (legacy {@code allowed.origins})
 * @param correlationHeader  request/response header carrying the correlation id
 */
@ConfigurationProperties("odeysys.web")
public record WebProperties(List<String> allowedOrigins, String correlationHeader) {
}
