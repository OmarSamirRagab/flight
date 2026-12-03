package com.odeysys.portal.supplier.repository;

import com.odeysys.portal.supplier.dto.SupplierOption;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * SQL of the suppliers and PCCs an agency may import PNRs from; same queries as legacy {@code SupplierControllerV2}
 * ({@code getSupplierListBasedOnPccClassificationAndAgency} / {@code getPCCBySupIdOrSupNameAndPccClassificationsAndGroupId}).
 */
@Repository
@RequiredArgsConstructor
public class SupplierRepository {

    private final JdbcClient jdbc;

    /** Suppliers of the agency whose credentials have one of the PCC classifications 2 (both) or {@code classification}. */
    public List<SupplierOption> findSuppliers(String agencyCode, int classification) {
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
                .params(agencyCode, classification, agencyCode, classification)
                .query((rs, i) -> new SupplierOption(rs.getString(1), rs.getInt(2)))
                .list();
    }

    /** PCCs (credentials) of a supplier for the agency group; named like suppliers, as legacy did. */
    public List<SupplierOption> findPccs(Integer supplierId, Integer groupId, int classification) {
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
                .params(supplierId, groupId, classification, supplierId, groupId, classification)
                .query((rs, i) -> new SupplierOption(rs.getString(1), rs.getInt(2)))
                .list();
    }
}
