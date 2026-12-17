package com.odeysys.admin.config;

import com.odeysys.common.file.FileLocations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AdminProperties.class)
public class AdminConfig {

    @Bean
    FileLocations fileLocations(AdminProperties properties) {
        AdminProperties.Files files = properties.files();
        return new FileLocations(files.root(), files.uploadDir(), files.storePath());
    }
}
