package com.odeysys.portal.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Portal-specific settings.
 *
 * @param frontendUrl  public URL of the portal frontend; password-reset links point to {@code <frontendUrl>/auth/reset}.
 *                     Legacy took the host from the request's Referer header, which a caller controls.
 * @param assetBaseUrl base URL that serves {@code /static/images/*} used by the e-mail templates (legacy: this WAR)
 * @param mail         e-mail addresses and contact details printed in e-mails
 * @param files        where stored files live
 */
@ConfigurationProperties("odeysys.portal")
public record PortalProperties(String frontendUrl, String assetBaseUrl, Mail mail, Files files) {

    /**
     * @param fromAddress          legacy {@code smtp.userName} (stored as sender in TT_TS_EMAIL_NOTIFICATION)
     * @param registrationNotifyTo legacy {@code odeysys.register.emailid}: who is told about new registrations
     * @param contactUsTo          legacy {@code business.contactus.email}: receives the contact-us form
     * @param adminContactNo       legacy {@code odeysys.admin.contact}
     * @param adminContactEmail    legacy {@code odeysys.admin.emailid}
     */
    public record Mail(String fromAddress, String registrationNotifyTo, String contactUsTo, String adminContactNo,
                       String adminContactEmail) {
    }

    /**
     * @param root      legacy {@code jboss.home.dir}: stored files are {@code <root>/fstore/...} and URLs in the
     *                  database are paths like {@code /fstore/airline/images/MS.jpg}
     * @param uploadDir legacy {@code uplift.temp.dir.path}: where {@code POST /v2/file/upload} writes new files
     * @param storePath legacy {@code tt.uploadfile.path}: where attached files are kept, relative to {@code root}
     *                  (e.g. {@code /fstore/uploads/}); the stored path is what the database records
     */
    public record Files(String root, String uploadDir, String storePath) {
    }
}
