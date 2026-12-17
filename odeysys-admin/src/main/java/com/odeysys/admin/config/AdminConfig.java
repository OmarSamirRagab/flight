package com.odeysys.admin.config;

import com.odeysys.common.bookingpayment.repository.WalletRepository;
import com.odeysys.common.file.FileLocations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AdminProperties.class)
@Import(WalletRepository.class) // its package needs beans of the portal, so it is not scanned
public class AdminConfig {

    @Bean
    FileLocations fileLocations(AdminProperties properties) {
        AdminProperties.Files files = properties.files();
        return new FileLocations(files.root(), files.uploadDir(), files.storePath());
    }
}
