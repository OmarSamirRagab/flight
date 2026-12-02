package com.odeysys.portal.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({PortalProperties.class, com.odeysys.portal.topup.gateway.PaymentGatewayProperties.class})
public class PortalConfig {
}
