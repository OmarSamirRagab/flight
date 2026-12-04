package com.odeysys.common.flight.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Airline booking-action rules ({@code TT_TS_AIRLINE_RULES_MAP} with its branch, agency and excluded-supplier tables)
 * that decide whether hold or direct booking is offered. SQL of legacy {@code FlightRestDaoImpl.checkIfOptionAllowed},
 * {@code checkExistanceRuleMap} ({@code QueryConstant.RULE_MAP_BRANCH}, {@code RULE_MAP_RESTRICTED_AGENCY},
 * {@code RULE_MAP_RESTRICTED_SUPPLIER}), {@code checkInternationalOrDomesticAirlineRuleMap}
 * ({@code INTERNATION_OR_DOMESTIC_AIRLINE}) and {@code GET_SUPPLIER_ID_BY_SERVICE_VENDOR}, parameters bound as legacy did.
 *
 * <p>Codes: {@code RULE_TYPE} 0 hold, 1 seat, 2 book; {@code AIRLINE_TYPE} 0 LCC, 1 GDS.</p>
 */
@Repository
@RequiredArgsConstructor
public class AirlineRuleRepository {

    private final JdbcClient jdbc;

    /** {@code IS_DOMESTIC}, {@code IS_INTERNATIONAL} as text (legacy parsed {@code toString()}), null when NULL. */
    public record RuleRow(String isDomestic, String isInternational) {
    }

    /** Legacy {@code checkIfOptionAllowed} with one airline type: at least one rule of that type for the airline. */
    public boolean hasRule(String ruleType, String airlineCode, String airlineType) {
        Long count = jdbc.sql("""
                        SELECT COUNT(*) FROM TT_TS_AIRLINE_RULES_MAP as rule
                        INNER JOIN TT_TS_AIRLINES as air on air.CONTENT_ID=rule.CONTENT_ID
                        WHERE rule.RULE_TYPE = ?
                        AND air.AIRLINE_CODE= ? AND rule.AIRLINE_TYPE=?""")
                .param(ruleType).param(airlineCode).param(airlineType)
                .query(Long.class).single();
        return count != null && count > 0;
    }

    /** {@code QueryConstant.INTERNATION_OR_DOMESTIC_AIRLINE}. */
    public List<RuleRow> domesticInternational(String ruleType, String airlineCode, String airlineType) {
        return jdbc.sql("""
                        SELECT IS_DOMESTIC,IS_INTERNATIONAL FROM TT_TS_AIRLINE_RULES_MAP as rule
                        LEFT JOIN TT_TS_AIRLINES as air on air.CONTENT_ID=rule.CONTENT_ID
                        WHERE rule.RULE_TYPE = ? AND air.AIRLINE_CODE= ? and rule.AIRLINE_TYPE = ?""")
                .param(ruleType).param(airlineCode).param(airlineType)
                .query((rs, i) -> new RuleRow(rs.getString(1), rs.getString(2))).list();
    }

    /** {@code QueryConstant.RULE_MAP_BRANCH}: rules of the airline assigned to the branch. */
    public List<RuleRow> branchRules(String ruleType, String airlineCode, String branchId, String airlineType) {
        return jdbc.sql("""
                        SELECT IS_DOMESTIC,IS_INTERNATIONAL,INT_VALUE,DOM_VALUE
                        FROM TT_TS_AIRLINE_RULES_MAP as rule
                        LEFT JOIN TT_TS_AIRLINES as air on air.CONTENT_ID=rule.CONTENT_ID
                        LEFT JOIN TT_TS_AIRLINE_BRANCH as branch on branch.CONTENT_ID=rule.CONTENT_ID
                        WHERE rule.RULE_TYPE = ? AND air.AIRLINE_CODE=? AND branch.SEQUENCE=rule.SEQUENCE
                        AND branch.BRANCH_ID=? AND rule.AIRLINE_TYPE = ?""")
                .param(ruleType).param(airlineCode).param(branchId).param(airlineType)
                .query((rs, i) -> new RuleRow(rs.getString(1), rs.getString(2))).list();
    }

    /** {@code RULE_MAP_RESTRICTED_AGENCY UNION ALL RULE_MAP_RESTRICTED_SUPPLIER}. */
    public List<RuleRow> agencyAndSupplierRules(String agencyId, String airlineCode, String ruleType,
                                                String airlineType, String supplierId) {
        return jdbc.sql("""
                        SELECT al_rt.IS_DOMESTIC, al_rt.IS_INTERNATIONAL, al_rt.INT_VALUE, al_rt.DOM_VALUE
                        FROM TT_TS_AIRLINES al
                        JOIN TT_TS_AIRLINE_RULES_MAP al_rt ON al_rt.CONTENT_ID = al.CONTENT_ID
                        LEFT JOIN TT_TS_AIRLINE_AGENCY al_ag ON al_ag.CONTENT_ID = al_rt.CONTENT_ID
                            AND al_ag.SEQUENCE = al_rt.SEQUENCE AND al_ag.AGENCY_ID = ?
                        WHERE al.AIRLINE_CODE = ? AND al_rt.RULE_TYPE = ?
                        AND (al_rt.HAS_AGENCY_EXCLUDED = 0 OR al_ag.AGENCY_ID IS NOT NULL) AND al_rt.AIRLINE_TYPE = ?
                        UNION ALL
                        SELECT IS_DOMESTIC, IS_INTERNATIONAL, INT_VALUE, DOM_VALUE
                        FROM TT_TS_AIRLINES al
                        LEFT JOIN TT_TS_AIRLINE_RULES_MAP al_rt ON al_rt.CONTENT_ID = al.CONTENT_ID
                        LEFT JOIN TT_TS_AIRLINE_EXCLUDED_SUPPLIERS supp ON supp.CONTENT_ID = al_rt.CONTENT_ID
                            AND supp.SEQUENCE = al_rt.SEQUENCE
                        WHERE al.AIRLINE_CODE = ? AND al_rt.RULE_TYPE = ? AND supp.SUPPLIER_ID = ? AND supp.IS_DELETED = 0""")
                .param(agencyId).param(airlineCode).param(ruleType).param(airlineType)
                .param(airlineCode).param(ruleType).param(supplierId)
                .query((rs, i) -> new RuleRow(rs.getString(1), rs.getString(2))).list();
    }

    /** {@code RULE_MAP_RESTRICTED_SUPPLIER}. */
    public List<RuleRow> supplierRules(String airlineCode, String ruleType, String supplierId) {
        return jdbc.sql("""
                        SELECT IS_DOMESTIC, IS_INTERNATIONAL, INT_VALUE, DOM_VALUE
                        FROM TT_TS_AIRLINES al
                        LEFT JOIN TT_TS_AIRLINE_RULES_MAP al_rt ON al_rt.CONTENT_ID = al.CONTENT_ID
                        LEFT JOIN TT_TS_AIRLINE_EXCLUDED_SUPPLIERS supp ON supp.CONTENT_ID = al_rt.CONTENT_ID
                            AND supp.SEQUENCE = al_rt.SEQUENCE
                        WHERE al.AIRLINE_CODE = ? AND al_rt.RULE_TYPE = ? AND supp.SUPPLIER_ID = ? AND supp.IS_DELETED = 0""")
                .param(airlineCode).param(ruleType).param(supplierId)
                .query((rs, i) -> new RuleRow(rs.getString(1), rs.getString(2))).list();
    }

    /** {@code GET_SUPPLIER_ID_BY_SERVICE_VENDOR}: the first {@code TT_TS_SUPPLIER} row of the name. */
    public Optional<Integer> findSupplierId(String supplierName) {
        return jdbc.sql("SELECT SUPPLIER_ID AS id FROM TT_TS_SUPPLIER WHERE SUPPLIER_NAME = ?")
                .param(supplierName).query(Integer.class).list().stream().findFirst();
    }
}
