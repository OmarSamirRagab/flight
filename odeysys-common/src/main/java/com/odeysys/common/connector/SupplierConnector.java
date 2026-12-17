package com.odeysys.common.connector;

import java.util.List;
import java.util.Optional;

/** A connector that serves some suppliers, named as in {@code TT_TS_SUPPLIER.SUPPLIER_NAME} (e.g. "Galileo"). */
public interface SupplierConnector {

    boolean supports(String supplierName);

    /** The first connector that serves this supplier; empty when none is installed or the name is null. */
    static <T extends SupplierConnector> Optional<T> find(List<T> connectors, String supplierName) {
        if (connectors == null || supplierName == null) {
            return Optional.empty();
        }
        return connectors.stream().filter(connector -> connector.supports(supplierName)).findFirst();
    }
}
