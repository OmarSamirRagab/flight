package com.odeysys.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Answers an unauthenticated request exactly like legacy {@code SessionExpirationFilter}: HTTP 307 with
 * {@code {"errorCode":307,"typeCode":null,"message":"Session has been expired. Please login again","technical":null}}.
 * The frontend redirects to its login page on this response.
 */
public class SessionExpiredEntryPoint implements AuthenticationEntryPoint {

    public static final String SESSION_EXPIRED_MESSAGE = "Session has been expired. Please login again";

    private final JsonMapper jsonMapper;

    public SessionExpiredEntryPoint(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("errorCode", HttpServletResponse.SC_TEMPORARY_REDIRECT);
        body.put("typeCode", null);
        body.put("message", SESSION_EXPIRED_MESSAGE);
        body.put("technical", null);
        response.setStatus(HttpServletResponse.SC_TEMPORARY_REDIRECT);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        jsonMapper.writeValue(response.getOutputStream(), body);
    }
}
