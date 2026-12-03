package com.odeysys.portal.supplier.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.supplier.dto.SupplierOption;
import com.odeysys.portal.supplier.repository.SupplierRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Suppliers and PCCs an agency may import PNRs from (PCC classification 0 = import only, 2 = both). Only agencies
 * with import PNR enabled may call them. Log messages keep the {@code [SupplierController]} prefix of the port.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SupplierService {

    static final String NOT_AUTHORIZED = "Not authorized";
    private static final int IMPORT_ONLY = 0;

    private final SupplierRepository repository;

    /** {@code GET /v2/supplier/suppliers-for-import}. */
    public List<SupplierOption> suppliersForImport(PortalSessionUser user) {
        requireImportPnr(user);
        try {
            return repository.findSuppliers(user.getAgencyCode(), IMPORT_ONLY);
        } catch (RuntimeException e) {
            log.error("[SupplierController][suppliersForImport] agency {}", user.getAgencyCode(), e);
            return List.of();
        }
    }

    /** {@code GET /v2/supplier/pcc-by-supplier}: PCCs (credentials) of a supplier for the agency. */
    public List<SupplierOption> pccBySupplier(PortalSessionUser user, Integer supplierId) {
        requireImportPnr(user);
        String group = user.getAgencyId() != null && !user.getAgencyId().isBlank() ? user.getAgencyId() : user.getBranchId();
        try {
            return repository.findPccs(supplierId, Integer.valueOf(group), IMPORT_ONLY);
        } catch (RuntimeException e) {
            log.error("[SupplierController][pccBySupplier] supplier {}", supplierId, e);
            return List.of();
        }
    }

    private static void requireImportPnr(PortalSessionUser user) {
        if (!user.isImportPnr()) {
            throw new LegacyErrorModelException(401, NOT_AUTHORIZED);
        }
    }
}
