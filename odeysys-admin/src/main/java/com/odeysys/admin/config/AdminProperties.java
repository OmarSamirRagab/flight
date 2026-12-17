package com.odeysys.admin.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Admin-specific settings.
 *
 * @param frontendUrl public URL of the admin frontend: reset-password links point to {@code <frontendUrl>/auth/reset}
 *                    and the e-mail images to {@code <frontendUrl>/static/images/}. Legacy took this host from the
 *                    request's Referer header, which a caller controls.
 * @param mail        e-mail addresses and contact details printed in e-mails
 */
@ConfigurationProperties("odeysys.admin")
public record AdminProperties(String frontendUrl, Mail mail) {

    /**
     * @param fromAddress       legacy {@code smtp.userName} (stored as sender in TT_TS_EMAIL_NOTIFICATION)
     * @param adminContactNo    legacy {@code odeysys.admin.contact}
     * @param adminContactEmail legacy {@code odeysys.admin.emailid}
     */
    public record Mail(String fromAddress, String adminContactNo, String adminContactEmail) {
    }
}
