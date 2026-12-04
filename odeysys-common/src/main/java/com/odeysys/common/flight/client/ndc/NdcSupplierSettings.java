package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.model.SupplierSettings;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Booking-step settings of the NDC integration service suppliers by database supplier name (legacy
 * {@code SupplierSettingsSingleton} over the {@code ndcsuppliers/*} classes and {@code SupplierSettingEnum}). The table
 * is {@code flight/ndc-supplier-settings.psv}; matching is case-sensitive, as legacy was.
 */
@Component
public class NdcSupplierSettings {

    private final Map<String, SupplierSettings> bySupplierName;

    public NdcSupplierSettings() {
        Map<String, SupplierSettings> map = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new ClassPathResource("flight/ndc-supplier-settings.psv").getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split("\\|");
                map.put(parts[0].trim(), new SupplierSettings(yes(parts[1]), yes(parts[2]), yes(parts[3]),
                        yes(parts[4]), yes(parts[5]), true));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        bySupplierName = Map.copyOf(map);
    }

    /** The settings of the name, {@link SupplierSettings#NONE} when it is not an NDC integration supplier. */
    public SupplierSettings of(String supplierName) {
        return supplierName == null ? SupplierSettings.NONE
                : bySupplierName.getOrDefault(supplierName, SupplierSettings.NONE);
    }

    /** Legacy {@code SupplierSettingsSingleton.isNdcIntegration}: the name is served by the NDC integration service. */
    public boolean isNdcIntegration(String supplierName) {
        return supplierName != null && bySupplierName.containsKey(supplierName);
    }

    Set<String> names() {
        return bySupplierName.keySet();
    }

    private static boolean yes(String value) {
        return "Y".equals(value.trim());
    }
}
