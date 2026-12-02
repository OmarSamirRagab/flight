package com.odeysys.common.config;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.cfg.EnumFeature;

/**
 * Keeps the JSON identical to the legacy apps (Jackson 2 with Spring 4.3 defaults), because the frontend must not
 * change. Jackson 3 changed several defaults; each line below restores the Jackson 2 behaviour.
 */
@Configuration(proxyBeanMethods = false)
public class JacksonCompatibilityConfig {

    @Bean
    JsonMapperBuilderCustomizer legacyJsonCompatibility() {
        return builder -> builder
                // Jackson 3 sorts properties alphabetically; legacy keeps declaration order.
                .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                // Legacy writes java.util.Date / Calendar as epoch millis; Jackson 3 writes ISO-8601 strings.
                .enable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                // Legacy accepts null for primitive fields (becomes 0/false); Jackson 3 fails.
                .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                // Legacy reads/writes enums by name(); Jackson 3 uses toString().
                .disable(EnumFeature.READ_ENUMS_USING_TO_STRING)
                .disable(EnumFeature.WRITE_ENUMS_USING_TO_STRING)
                // Legacy (Spring's builder) ignores unknown JSON properties.
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }
}
