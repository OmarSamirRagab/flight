package com.odeysys.portal.supplier.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.supplier.dto.SupplierOption;
import com.odeysys.portal.supplier.service.SupplierService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Suppliers and PCCs an agency may import PNRs from; same paths and queries as legacy {@code SupplierControllerV2}
 * ({@code getSupplierListBasedOnPccClassificationAndAgency} / {@code getPCCBySupIdOrSupNameAndPccClassificationsAndGroupId},
 * PCC classification 0 = import only, 2 = both). Only agencies with import PNR enabled may call them.
 */
@RestController
@RequestMapping("/v2/supplier")
@RequiredArgsConstructor
public class SupplierController {

    private final SupplierService service;

    @GetMapping("/suppliers-for-import")
    public List<SupplierOption> suppliersForImport(@AuthenticationPrincipal PortalSessionUser user) {
        return service.suppliersForImport(user);
    }

    /** PCCs (credentials) of a supplier for the agency; legacy reused the supplier field names for them. */
    @GetMapping("/pcc-by-supplier")
    public List<SupplierOption> pccBySupplier(@AuthenticationPrincipal PortalSessionUser user,
                                              @RequestParam Integer supplierId) {
        return service.pccBySupplier(user, supplierId);
    }
}
