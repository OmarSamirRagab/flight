package com.odeysys.portal.config;

import com.odeysys.common.file.FileLocations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({PortalProperties.class, com.odeysys.portal.topup.client.PaymentGatewayProperties.class})
public class PortalConfig {

    @Bean
    FileLocations fileLocations(PortalProperties properties) {
        PortalProperties.Files files = properties.files();
        return new FileLocations(files.root(), files.uploadDir(), files.storePath());
    }
}
