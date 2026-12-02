package com.odeysys.portal;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Agent portal. Scans {@code com.odeysys.common} (shared with the future admin app) and {@code com.odeysys.portal}. */
@SpringBootApplication(scanBasePackages = "com.odeysys")
public class PortalApplication {

    public static void main(String[] args) {
        SpringApplication.run(PortalApplication.class, args);
    }
}
