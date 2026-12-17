package com.odeysys.admin.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Admin-specific settings.
 *
 * @param frontendUrl public URL of the admin frontend: reset-password links point to {@code <frontendUrl>/auth/reset}
 *                    and the e-mail images to {@code <frontendUrl>/static/images/}. Legacy took this host from the
 *                    request's Referer header, which a caller controls.
 * @param mail        e-mail addresses and contact details printed in e-mails
 * @param files       directories of uploaded and stored files
 * @param bookingRefPrefix legacy {@code booking.ref.pref}: prefix of top-up references and transaction ids, as the portal's
 */
@ConfigurationProperties("odeysys.admin")
public record AdminProperties(String frontendUrl, Mail mail, Files files, String bookingRefPrefix) {

    /**
     * @param fromAddress       legacy {@code smtp.userName} (stored as sender in TT_TS_EMAIL_NOTIFICATION)
     * @param adminContactNo    legacy {@code odeysys.admin.contact}
     * @param adminContactEmail legacy {@code odeysys.admin.emailid}
     */
    public record Mail(String fromAddress, String adminContactNo, String adminContactEmail) {
    }

    /** See {@link com.odeysys.common.file.FileLocations}; {@code storePath} is legacy {@code tt.org.file.path}. */
    public record Files(String root, String uploadDir, String storePath) {
    }
}
