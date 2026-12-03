package com.odeysys.common.messaging.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The internal NDC Messaging service that sends SMS / WhatsApp / e-mail.
 *
 * @param url           single-message endpoint (legacy {@code NDC.messaging.url}): OTPs
 * @param recipientsUrl e-mail-to-recipients endpoint (legacy {@code NDC.messaging.url.recipients}): system e-mails
 * @param clientId      legacy {@code client.id}
 * @param apiKey        legacy {@code api.key}
 * @param accept        legacy {@code accept}
 */
@ConfigurationProperties("odeysys.messaging")
public record NdcMessagingProperties(String url, String recipientsUrl, String clientId, String apiKey, String accept) {
}
