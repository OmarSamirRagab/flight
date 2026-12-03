package com.odeysys.common.flight.client.ndc;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Which database suppliers are served by the internal NDC integration service, and as which service supplier and
 * market (credentials selector). Replaces legacy {@code ndcintegration/refactor/enums/SupplierEnum}; the table is in
 * {@code flight/ndc-suppliers.psv}. Matching is case-sensitive, as legacy dispatch was.
 */
@Component
public class NdcSupplierCatalog {

    /** @param serviceSupplier the service's {@code supplier} value; @param market its {@code credentialsSelector} */
    public record NdcSupplier(String supplierName, String serviceSupplier, String market) {
    }

    private final Map<String, NdcSupplier> bySupplierName;

    public NdcSupplierCatalog() {
        Map<String, NdcSupplier> map = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new ClassPathResource("flight/ndc-suppliers.psv").getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split("\\|");
                map.put(parts[0].trim(), new NdcSupplier(parts[0].trim(), parts[1].trim(), parts[2].trim()));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        bySupplierName = Map.copyOf(map);
    }

    public Optional<NdcSupplier> find(String supplierName) {
        return Optional.ofNullable(bySupplierName.get(supplierName));
    }

    public int size() {
        return bySupplierName.size();
    }
}
