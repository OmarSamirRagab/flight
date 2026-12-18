package com.odeysys.admin;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Admin app. Scans {@code com.odeysys.admin} and only the shared packages of {@code com.odeysys.common} that the
 * ported admin features use: the booking and payment packages there need beans that only the portal provides
 * (e.g. the bank gateway). Add a package here when an admin feature starts using it.
 */
@SpringBootApplication(scanBasePackages = {
        "com.odeysys.admin",
        "com.odeysys.common.config",
        "com.odeysys.common.error",
        "com.odeysys.common.file",
        "com.odeysys.common.jdbc",
        "com.odeysys.common.json",
        "com.odeysys.common.messaging",
        "com.odeysys.common.otp",
        "com.odeysys.common.quotation",
        "com.odeysys.common.security",
        "com.odeysys.common.settings",
        "com.odeysys.common.topup",
        "com.odeysys.common.user",
        "com.odeysys.common.web",
})
public class AdminApplication {

    public static void main(String[] args) {
        SpringApplication.run(AdminApplication.class, args);
    }
}
