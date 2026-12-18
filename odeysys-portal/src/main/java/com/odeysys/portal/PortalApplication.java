package com.odeysys.portal;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.ComponentScan.Filter;
import org.springframework.context.annotation.FilterType;

/**
 * Agent portal. Scans every {@code com.odeysys} module except the admin app and the launcher, which are on the
 * classpath when odeysys-server runs both apps in one process.
 */
@SpringBootApplication
@ComponentScan(basePackages = "com.odeysys", excludeFilters = {
        // The first two are what @SpringBootApplication sets on its own scan.
        @Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
        @Filter(type = FilterType.CUSTOM, classes = AutoConfigurationExcludeFilter.class),
        @Filter(type = FilterType.REGEX, pattern = "com\\.odeysys\\.(admin|server)\\..*"),
})
public class PortalApplication {

    public static void main(String[] args) {
        SpringApplication.run(PortalApplication.class, args);
    }
}
