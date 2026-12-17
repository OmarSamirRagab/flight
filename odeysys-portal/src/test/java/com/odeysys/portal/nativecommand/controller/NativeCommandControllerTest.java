package com.odeysys.portal.nativecommand.controller;

import com.odeysys.common.connector.NativeCommandConnector;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.portal.auth.model.PortalSessionUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NativeCommandControllerTest {

    @Test
    void withoutAConsoleConnectorTheConsoleIsNotAvailable() {
        NativeCommandController controller = new NativeCommandController(
                new StaticListableBeanFactory().getBeanProvider(NativeCommandConnector.class));
        PortalSessionUser user = PortalSessionUser.builder().userId(7).agencyCode("AGN1").nativeCommand(true)
                .products(List.of()).build();

        assertThatThrownBy(() -> controller.credentials(user)).isInstanceOfSatisfying(LegacyApiException.class,
                e -> assertThat(e.getStatus()).isEqualTo(409))
                .hasMessage(NativeCommandController.NOT_AVAILABLE);
    }
}
