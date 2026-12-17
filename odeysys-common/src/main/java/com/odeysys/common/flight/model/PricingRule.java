package com.odeysys.common.flight.model;

import com.odeysys.common.flight.service.OfferPricer;
import com.odeysys.common.flight.service.RuleMatcher;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * One active flight pricing rule ({@code TT_TS_RULES}, rule group {@code proFlight}) with its criteria
 * ({@code TT_TS_RULE_CRITERIA}) and per-segment amounts ({@code TT_TS_RULE_SEGMENT}). Legacy turned these rows into
 * Drools rules (`SimulationRuleService`); {@link RuleMatcher} and {@link OfferPricer} evaluate them directly.
 *
 * @param type         0 markup, 1 discount, 2 service charge, 4 reissue service charge (3 cancellation is not loaded)
 * @param countries    {@code COUNTRY}: the session country must be one of them
 * @param criteriaLevel 2: branch/staff users only (never agents), 3: agents only, 4: user groups (never matched,
 *                     see README), other: everyone
 * @param branches     {@code EXCLUDED_BRANCH}; {@code excludeBranches} ({@code IS_EXCLUDED_BRANCH}) says whether the
 *                     list excludes or is the only branches allowed
 * @param organizations {@code EXCLUDED_ORG}; {@code excludeOrganizations} ({@code IS_CONTAIN}) likewise for agencies
 * @param criteria     the condition, already reduced as legacy did: first criterion per attribute, in attribute order
 * @param bySegment    {@code RULE_IS_BY_SEGMENT}: amounts depend on the number of segments ({@code segmentCharges})
 */
public record PricingRule(
        int uid,
        int type,
        LocalDate startDate,
        LocalDate endDate,
        Set<String> countries,
        int criteriaLevel,
        Set<String> branches,
        boolean excludeBranches,
        Set<String> organizations,
        boolean excludeOrganizations,
        List<Criterion> criteria,
        boolean bySegment,
        PaxCharge adult,
        PaxCharge child,
        PaxCharge infant,
        List<SegmentCharge> segmentCharges) {

    public static final int MARKUP = 0;
    public static final int DISCOUNT = 1;
    public static final int SERVICE_CHARGE = 2;
    /** Only the reissue reads it; {@link OfferPricer} ignores it. */
    public static final int REISSUE_SERVICE_CHARGE = 4;

    /**
     * @param relation  0 {@code &&}, 1 {@code ||}: joins this criterion to the previous one (ignored on the first)
     * @param attribute attribute name ({@code TT_RULES_ATTR_MAP.ATTRIBUTE_NAME}); @param attrType its ATTR_TYPE
     * @param operator  {@code OPERATOR_TYPE}: 0 in, 1 not in, 2 =, 3 !=, 4 <, 5 >, 6 <=, 7 >=, 8 matches,
     *                  9 not matches, 10 between
     */
    public record Criterion(int relation, String attribute, int attrType, int operator, String value) {
    }

    /**
     * Amount of one passenger type. @param amountType 0 percentage, 1 fixed amount, {@code null} = none (adds 0);
     * @param fareType basis of a percentage: 0 total fare, 1 base fare, 2 "Y-type base" (always 0 in legacy)
     */
    public record PaxCharge(BigDecimal value, Integer amountType, Integer fareType) {
    }

    /** {@code TT_TS_RULE_SEGMENT}: amounts used when the offer has exactly {@code segments} segments. */
    public record SegmentCharge(int segments, PaxCharge adult, PaxCharge child, PaxCharge infant) {
    }
}
