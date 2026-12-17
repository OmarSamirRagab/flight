package com.odeysys.admin.config;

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
 * Swagger / OpenAPI description of the admin API. Only loaded when {@code springdoc.api-docs.enabled} is true
 * ({@code SWAGGER_ENABLED}). Log in with {@code POST /Admin2/loginAction} from the Swagger page; the browser then
 * sends the JSESSIONID cookie on the next calls.
 */
@Configuration
@ConditionalOnProperty(name = "springdoc.api-docs.enabled", havingValue = "true")
public class OpenApiConfig {

    static final String SESSION_SCHEME = "session";

    private static final String[] COMPANY_PATHS = {"/Admin2/department/**", "/Admin2/role/**", "/Admin2/Staff/**",
            "/Admin2/lookup/**", "/Admin2/operatingCountry/**", "/Master2/Branch/**",
            "/Admin2/UserLockManager/**", "/Admin2/agency/**", "/userManagement2/agent/**"};

    @Bean
    OpenAPI adminOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Odeysys admin API")
                        .version("v2")
                        .description("""
                                Same URLs, request/response JSON and error bodies as the legacy odeysysadmin WAR.

                                1. Log in with `POST /Admin2/loginAction` (and the `/Admin2/otp/*` steps when OTP is on).
                                2. The JSESSIONID cookie is then sent by the browser on every call ("Try it out")."""))
                .components(new Components().addSecuritySchemes(SESSION_SCHEME, new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.COOKIE)
                        .name("JSESSIONID")
                        .description("Session cookie set by /Admin2/loginAction")))
                .addSecurityItem(new SecurityRequirement().addList(SESSION_SCHEME));
    }

    @Bean
    GroupedOpenApi authApi() {
        return GroupedOpenApi.builder().group("1-auth").pathsToMatch("/Admin2/**", "/settings/password")
                .pathsToExclude(COMPANY_PATHS).build();
    }

    @Bean
    GroupedOpenApi companyApi() {
        return GroupedOpenApi.builder().group("2-company")
                .pathsToMatch(COMPANY_PATHS).build();
    }

    @Bean
    GroupedOpenApi allApi() {
        return GroupedOpenApi.builder().group("9-all").pathsToMatch("/**").build();
    }
}
