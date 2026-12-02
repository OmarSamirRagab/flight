package com.odeysys.portal.supplier;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.portal.auth.session.PortalSessionUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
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
@Slf4j
@RestController
@RequestMapping("/v2/supplier")
@RequiredArgsConstructor
public class SupplierController {

    static final String NOT_AUTHORIZED = "Not authorized";
    private static final int IMPORT_ONLY = 0;

    private final JdbcClient jdbc;

    @JsonPropertyOrder({"supplierName", "supplierId"})
    public record SupplierOption(String supplierName, Integer supplierId) {
    }

    @GetMapping("/suppliers-for-import")
    public List<SupplierOption> suppliersForImport(@AuthenticationPrincipal PortalSessionUser user) {
        requireImportPnr(user);
        try {
            return jdbc.sql("""
                            SELECT DISTINCT sm.SUPPLIER_NAME, sm.SUPPLIER_ID
                            FROM TT_TS_SUPPLIER sm
                            INNER JOIN TT_TS_SUPPLIER_CREDENTIAL cred ON sm.SUPPLIER_ID = cred.SUPPLIER_ID
                            INNER JOIN TT_ORG_PRODUCTS_SUPPLIER_MAP ps ON (sm.SUPPLIER_ID = ps.SUPPLIER_ID AND cred.CREDENTIAL_ID = ps.CREDENTIAL_ID)
                            INNER JOIN TT_ORGANIZATION om ON ps.ORGANIZATION_ID = om.ORGANIZATION_ID
                            INNER JOIN TT_TS_SUPPLIER_PRODUCTS prod ON prod.SUPPLIER_ID = sm.SUPPLIER_ID
                            WHERE ps.PRODUCT_ID = 1 AND cred.STATUS = 1 AND sm.STATUS = 1 AND sm.APPROVAL_STATUS = 1
                              AND prod.PRODUCT_TYPE != 1 AND om.ORGANIZATION_ID = ? AND cred.PCC_CLASSIFICATION IN (2, ?)
                            UNION ALL
                            SELECT DISTINCT sm.SUPPLIER_NAME, sm.SUPPLIER_ID
                            FROM TT_TS_SUPPLIER sm
                            INNER JOIN TT_TS_SUPPLIER_CREDENTIAL cred ON sm.SUPPLIER_ID = cred.SUPPLIER_ID
                            INNER JOIN TT_ORG_PCC_MAP opm ON (sm.SUPPLIER_ID = opm.SUPPLIER_ID AND cred.CREDENTIAL_ID = opm.CREDENTIAL_ID)
                            INNER JOIN TT_ORGANIZATION om ON opm.ORGANIZATION_ID = om.ORGANIZATION_ID
                            INNER JOIN TT_TS_SUPPLIER_PRODUCTS prod ON prod.SUPPLIER_ID = sm.SUPPLIER_ID
                            WHERE cred.PRODUCT_ID = 1 AND cred.STATUS = 1 AND sm.STATUS = 1 AND sm.APPROVAL_STATUS = 1
                              AND prod.PRODUCT_TYPE = 1 AND opm.PCC_CODE_TYPE = 0 AND om.ORGANIZATION_ID = ?
                              AND cred.PCC_CLASSIFICATION IN (2, ?)""")
                    .params(user.getAgencyCode(), IMPORT_ONLY, user.getAgencyCode(), IMPORT_ONLY)
                    .query((rs, i) -> new SupplierOption(rs.getString(1), rs.getInt(2)))
                    .list();
        } catch (RuntimeException e) {
            log.error("[SupplierController][suppliersForImport] agency {}", user.getAgencyCode(), e);
            return List.of();
        }
    }

    /** PCCs (credentials) of a supplier for the agency; legacy reused the supplier field names for them. */
    @GetMapping("/pcc-by-supplier")
    public List<SupplierOption> pccBySupplier(@AuthenticationPrincipal PortalSessionUser user,
                                              @RequestParam Integer supplierId) {
        requireImportPnr(user);
        String group = user.getAgencyId() != null && !user.getAgencyId().isBlank() ? user.getAgencyId() : user.getBranchId();
        try {
            return jdbc.sql("""
                            SELECT DISTINCT cred.CREDENTIAL_NAME, cred.CREDENTIAL_ID
                            FROM TT_TS_SUPPLIER sm
                            INNER JOIN TT_TS_SUPPLIER_CREDENTIAL cred ON sm.SUPPLIER_ID = cred.SUPPLIER_ID
                            INNER JOIN TT_ORG_PRODUCTS_SUPPLIER_MAP ps ON (sm.SUPPLIER_ID = ps.SUPPLIER_ID AND cred.CREDENTIAL_ID = ps.CREDENTIAL_ID)
                            INNER JOIN TT_ORGANIZATION om ON ps.ORGANIZATION_ID = om.ORGANIZATION_ID
                            INNER JOIN TT_TS_SUPPLIER_PRODUCTS prod ON prod.SUPPLIER_ID = sm.SUPPLIER_ID
                            WHERE ps.PRODUCT_ID = 1 AND cred.STATUS = 1 AND sm.STATUS = 1 AND sm.APPROVAL_STATUS = 1
                              AND prod.PRODUCT_TYPE != 1 AND sm.SUPPLIER_ID = ? AND om.GROUP_ID = ?
                              AND cred.PCC_CLASSIFICATION IN (2, ?)
                            UNION ALL
                            SELECT DISTINCT cred.CREDENTIAL_NAME, cred.CREDENTIAL_ID
                            FROM TT_TS_SUPPLIER sm
                            INNER JOIN TT_TS_SUPPLIER_CREDENTIAL cred ON sm.SUPPLIER_ID = cred.SUPPLIER_ID
                            INNER JOIN TT_ORG_PCC_MAP opm ON (sm.SUPPLIER_ID = opm.SUPPLIER_ID AND cred.CREDENTIAL_ID = opm.CREDENTIAL_ID)
                            INNER JOIN TT_ORGANIZATION om ON opm.ORGANIZATION_ID = om.ORGANIZATION_ID
                            INNER JOIN TT_TS_SUPPLIER_PRODUCTS prod ON prod.SUPPLIER_ID = sm.SUPPLIER_ID
                            WHERE cred.PRODUCT_ID = 1 AND cred.STATUS = 1 AND sm.STATUS = 1 AND sm.APPROVAL_STATUS = 1
                              AND prod.PRODUCT_TYPE = 1 AND opm.PCC_CODE_TYPE = 0 AND sm.SUPPLIER_ID = ? AND om.GROUP_ID = ?
                              AND cred.PCC_CLASSIFICATION IN (2, ?)""")
                    .params(supplierId, Integer.valueOf(group), IMPORT_ONLY, supplierId, Integer.valueOf(group), IMPORT_ONLY)
                    .query((rs, i) -> new SupplierOption(rs.getString(1), rs.getInt(2)))
                    .list();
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
