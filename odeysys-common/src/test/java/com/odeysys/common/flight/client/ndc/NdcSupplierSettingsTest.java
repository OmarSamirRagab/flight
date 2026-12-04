package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.model.SupplierSettings;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class NdcSupplierSettingsTest {

    private final NdcSupplierSettings settings = new NdcSupplierSettings();

    @Test
    void coversExactlyTheCatalogNames() {
        NdcSupplierCatalog catalog = new NdcSupplierCatalog();
        assertThat(settings.names()).hasSize(catalog.size());
        settings.names().forEach(name -> assertThat(catalog.find(name)).as(name).isPresent());
    }

    @Test
    void ancillaryOrSeatSuppliersAreTheV2FlowOnes() {
        Set<String> v2 = settings.names().stream()
                .filter(name -> settings.of(name).ancillaryFlow() || settings.of(name).seatMap())
                .collect(Collectors.toSet());
        assertThat(v2).isEqualTo(NdcShoppingConnector.V2_SUPPLIERS);
    }

    @Test
    void familiesMatchTheLegacyClasses() {
        assertThat(settings.of("AegeanKSA")).isEqualTo(new SupplierSettings(true, true, true, false, false, true));
        assertThat(settings.of("AegeanUAE")).isEqualTo(new SupplierSettings(true, true, false, false, false, true));
        assertThat(settings.of("FlyNasKSA")).isEqualTo(new SupplierSettings(false, true, true, true, true, true));
        assertThat(settings.of("FlyNas")).isEqualTo(new SupplierSettings(false, true, true, true, false, true));
        assertThat(settings.of("FlyAdealKWI")).isEqualTo(new SupplierSettings(false, true, true, true, false, true));
        assertThat(settings.of("JazeeraV4KSA")).isEqualTo(new SupplierSettings(true, true, true, true, false, true));
        assertThat(settings.of("OmanAirUAE")).isEqualTo(new SupplierSettings(true, false, true, false, false, true));
        assertThat(settings.of("IndiaAirLine")).isEqualTo(new SupplierSettings(false, true, true, true, false, true));
        assertThat(settings.of("FlyDubiUAE")).isEqualTo(new SupplierSettings(true, true, false, false, false, true));
        assertThat(settings.of("NDCGal")).isEqualTo(new SupplierSettings(true, false, false, false, false, true));
        assertThat(settings.of("ShoraNDC")).isEqualTo(new SupplierSettings(false, false, false, false, false, true));
        assertThat(settings.of("flydubi")).isEqualTo(SupplierSettings.NONE);
        assertThat(settings.isNdcIntegration("TarcoKWI")).isTrue();
        assertThat(settings.isNdcIntegration("Galileo")).isFalse();
    }
}
