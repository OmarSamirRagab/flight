package com.odeysys.portal.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger / OpenAPI description of the portal API. Only loaded when {@code springdoc.api-docs.enabled} is true
 * ({@code SWAGGER_ENABLED}). Authentication is the legacy JSESSIONID session: log in with
 * {@code POST /v2/auth/loginAction} from the Swagger page and the browser sends the cookie on the next calls.
 */
@Configuration
@ConditionalOnProperty(name = "springdoc.api-docs.enabled", havingValue = "true")
public class OpenApiConfig {

    static final String SESSION_SCHEME = "session";

    @Bean
    OpenAPI portalOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Odeysys agent portal API")
                        .version("v2")
                        .description("""
                                Same URLs, request/response JSON and error bodies as the legacy odeysysportal WAR.

                                1. Log in with `POST /v2/auth/loginAction` (and the OTP steps when the user has OTP).
                                2. The JSESSIONID cookie is then sent by the browser on every call ("Try it out").
                                3. Booking steps after fare confirmation need the `FlightToken` header returned by \
                                `POST /v2/booking/fare-confirmation`."""))
                .components(new Components().addSecuritySchemes(SESSION_SCHEME, new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.COOKIE)
                        .name("JSESSIONID")
                        .description("Session cookie set by /v2/auth/loginAction")))
                .addSecurityItem(new SecurityRequirement().addList(SESSION_SCHEME));
    }

    @Bean
    GroupedOpenApi authApi() {
        return GroupedOpenApi.builder().group("1-auth").pathsToMatch("/v2/auth/**", "/settings/password").build();
    }

    @Bean
    GroupedOpenApi flightApi() {
        return GroupedOpenApi.builder().group("2-flight-booking")
                .pathsToMatch("/Booking2/**", "/v2/booking/**", "/v2/booking-status", "/v2/agency-booking-status",
                        "/v2/search-booking")
                .build();
    }

    @Bean
    GroupedOpenApi allApi() {
        return GroupedOpenApi.builder().group("9-all").pathsToMatch("/**").build();
    }
}
