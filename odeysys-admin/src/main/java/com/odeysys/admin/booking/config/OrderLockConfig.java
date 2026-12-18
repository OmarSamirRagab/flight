package com.odeysys.admin.booking.config;

import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository;
import com.odeysys.common.bookingdetails.service.OrderLockService;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;

/**
 * Only the order lock of {@code common.bookingdetails}: the rest of that package needs beans the admin does not have.
 * Scanned, not imported, so the beans keep their usual names where the whole package is scanned too.
 */
@Configuration
@ComponentScan(basePackages = "com.odeysys.common.bookingdetails", useDefaultFilters = false,
        includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE,
                classes = {OrderLockService.class, OrderWorkflowRepository.class}))
public class OrderLockConfig {
}
