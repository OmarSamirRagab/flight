package com.odeysys.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Gives every request a correlation id: taken from the incoming header when present, otherwise generated.
 * It is put in the logging MDC (so every log line carries it), echoed in the response header and used as
 * {@code traceId} in {@link com.odeysys.common.error.api.ApiError}.
 */
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String MDC_KEY = "correlationId";

    private final String headerName;

    public CorrelationIdFilter(String headerName) {
        this.headerName = headerName;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String incoming = request.getHeader(headerName);
        String correlationId = isSafe(incoming) ? incoming : UUID.randomUUID().toString();
        MDC.put(MDC_KEY, correlationId);
        response.setHeader(headerName, correlationId);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    /** Only short ids of safe characters are reused, so a client cannot inject text into log lines. */
    private static boolean isSafe(String value) {
        return StringUtils.hasText(value) && value.length() <= 64 && value.matches("[A-Za-z0-9._-]+");
    }
}
