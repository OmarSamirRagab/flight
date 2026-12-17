package com.odeysys.common.flight.repository;

import com.odeysys.common.flight.model.PricingRule;
import com.odeysys.common.jdbc.JdbcTimes;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Loads the active flight pricing rules. Legacy rebuilt its Drools session when {@code TT_TS_PRODUCTS.RULE_LAST_UPDATED}
 * of {@code proFlight} changed; here the parsed rules are cached until that timestamp or the date changes (the rule
 * query depends on "yesterday").
 */
@Slf4j
@Repository
public class PricingRuleRepository {

    private static final String RULE_GROUP = "proFlight";
    private static final String FACT_ENTITY = "RulesFlightBean";

    private final JdbcClient jdbc;
    private volatile Snapshot snapshot;

    public PricingRuleRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private record Snapshot(LocalDateTime ruleLastUpdated, LocalDate loadedOn, List<PricingRule> rules) {
    }

    public List<PricingRule> activeRules() {
        LocalDateTime lastUpdated = jdbc.sql("SELECT MAX(RULE_LAST_UPDATED) FROM TT_TS_PRODUCTS WHERE PRODUCT_CODE = ?")
                .param(RULE_GROUP).query((rs, n) -> JdbcTimes.localDateTime(rs, 1)).optional().orElse(null);
        Snapshot current = snapshot;
        LocalDate today = LocalDate.now();
        if (current != null && today.equals(current.loadedOn()) && Objects.equals(lastUpdated, current.ruleLastUpdated())) {
            return current.rules();
        }
        List<PricingRule> rules = load(today);
        snapshot = new Snapshot(lastUpdated, today, rules);
        log.info("[PricingRuleRepository][activeRules] loaded {} flight pricing rules", rules.size());
        return rules;
    }

    /** {@code RULE_ENGINE_STATUS} of active suppliers by name; legacy treated a missing name as enabled. */
    public Map<String, Boolean> ruleEngineStatusBySupplier() {
        Map<String, Boolean> status = new HashMap<>();
        jdbc.sql("SELECT SUPPLIER_NAME, RULE_ENGINE_STATUS FROM TT_TS_SUPPLIER WHERE STATUS = 1")
                .query((rs, n) -> {
                    Object value = rs.getObject(2);
                    // tinyint(1): the MySQL driver returns Boolean; other widths a number.
                    boolean enabled = value instanceof Boolean b ? b : value instanceof Number number && number.intValue() != 0;
                    status.put(rs.getString(1), enabled);
                    return null;
                }).list();
        return status;
    }

    private record Attribute(int uid, String name, int type) {
    }

    private record RuleRow(int uid, int type, LocalDate startDate, LocalDate endDate, Set<String> countries,
                           int criteriaLevel, Set<String> branches, boolean excludeBranches,
                           Set<String> organizations, boolean excludeOrganizations, boolean bySegment,
                           PricingRule.PaxCharge adult, PricingRule.PaxCharge child, PricingRule.PaxCharge infant) {
    }

    private record CriterionRow(int ruleUid, int order, Integer attrUid, int operator, String value, Integer relation) {
    }

    private List<PricingRule> load(LocalDate today) {
        // Mapped attributes in their order: legacy kept only the first criterion of each, in this order.
        List<Attribute> attributes = jdbc.sql("""
                        SELECT m.RULES_ATTR_UID, m.ATTRIBUTE_NAME, m.ATTR_TYPE
                        FROM TT_RULES_ATTR_MAP m JOIN TT_RULES_ATTR_CATEGORY c ON c.RULES_ATTR_CAT_UID = m.RULES_ATTR_CAT_UID
                        WHERE c.RULE_GROUP_NAME = ? AND c.STATUS = 1 AND m.STATUS > 0 AND m.ENTITY_NAME = ?
                        ORDER BY m.RULES_ATTR_UID""")
                .params(RULE_GROUP, FACT_ENTITY)
                .query((rs, n) -> new Attribute(rs.getInt(1), rs.getString(2), rs.getInt(3)))
                .list();

        LocalDateTime yesterday = today.minusDays(1).atStartOfDay();
        Map<Integer, RuleRow> rows = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT RULES_UID, RULE_TYPE, RULE_START_DATE, RULE_END_DATE, COUNTRY, CRITERIA_LEVEL,
                               EXCLUDED_BRANCH, IS_EXCLUDED_BRANCH, EXCLUDED_ORG, IS_CONTAIN, RULE_IS_BY_SEGMENT,
                               MARKUP_VALUE, MARKUP_TYPE, FARE_TYPE, MARKUP_VALUE_CHILD, MARKUP_TYPE_CHILD, FARE_TYPE_CHILD,
                               MARKUP_VALUE_INFANT, MARKUP_TYPE_INFANT, FARE_TYPE_INFANT
                        FROM TT_TS_RULES
                        WHERE RULE_GROUP_ID = ? AND STATUS = 1 AND APPROVAL_STATUS = 1 AND RULE_END_DATE > ?
                          AND RULE_TYPE IN (0, 1, 2, 4)
                        ORDER BY LAST_MOD_TIME""")
                .params(RULE_GROUP, Timestamp.valueOf(yesterday))
                .query((rs, n) -> {
                    rows.put(rs.getInt(1), new RuleRow(rs.getInt(1), rs.getInt(2),
                            date(JdbcTimes.localDateTime(rs, 3)), date(JdbcTimes.localDateTime(rs, 4)), csv(rs.getString(5)),
                            rs.getInt(6), csv(rs.getString(7)), rs.getBoolean(8), csv(rs.getString(9)),
                            rs.getBoolean(10), rs.getBoolean(11),
                            new PricingRule.PaxCharge(rs.getBigDecimal(12), (Integer) rs.getObject(13), (Integer) rs.getObject(14)),
                            new PricingRule.PaxCharge(rs.getBigDecimal(15), (Integer) rs.getObject(16), (Integer) rs.getObject(17)),
                            new PricingRule.PaxCharge(rs.getBigDecimal(18), (Integer) rs.getObject(19), (Integer) rs.getObject(20))));
                    return null;
                }).list();
        if (rows.isEmpty()) {
            return List.of();
        }

        Map<Integer, List<CriterionRow>> criteria = new HashMap<>();
        jdbc.sql("""
                        SELECT c.RULES_UID, c.CRITERIA_ORDER, c.RULES_ATTR_UID, c.OPERATOR_TYPE, c.CRITERIA_VALUE,
                               c.CRITERIA_RELATION_OPERATOR
                        FROM TT_TS_RULE_CRITERIA c WHERE c.RULES_UID IN (:uids)
                        ORDER BY c.RULES_UID, c.CRITERIA_ORDER, c.RULE_CRITERIA_UID""")
                .param("uids", List.copyOf(rows.keySet()))
                .query((rs, n) -> new CriterionRow(rs.getInt(1), rs.getInt(2), (Integer) rs.getObject(3), rs.getInt(4),
                        rs.getString(5), (Integer) rs.getObject(6)))
                .list()
                .forEach(row -> criteria.computeIfAbsent(row.ruleUid(), k -> new ArrayList<>()).add(row));

        Map<Integer, List<PricingRule.SegmentCharge>> segments = new HashMap<>();
        jdbc.sql("""
                        SELECT RULES_UID, NUM_OF_SEGMENT, ADULT_RULE_VALUE, ADULT_RULE_CALCULATION_TYPE, ADULT_RULE_FARE_TYPE,
                               CHILD_RULE_VALUE, CHILD_RULE_CALCULATION_TYPE, CHILD_RULE_FARE_TYPE,
                               INFANT_RULE_VALUE, INFANT_RULE_CALCULATION_TYPE, INFANT_RULE_FARE_TYPE
                        FROM TT_TS_RULE_SEGMENT WHERE RULES_UID IN (:uids) ORDER BY RULES_UID, ID""")
                .param("uids", List.copyOf(rows.keySet()))
                .query((rs, n) -> {
                    segments.computeIfAbsent(rs.getInt(1), k -> new ArrayList<>()).add(new PricingRule.SegmentCharge(
                            rs.getInt(2),
                            new PricingRule.PaxCharge(rs.getBigDecimal(3), (Integer) rs.getObject(4), (Integer) rs.getObject(5)),
                            new PricingRule.PaxCharge(rs.getBigDecimal(6), (Integer) rs.getObject(7), (Integer) rs.getObject(8)),
                            new PricingRule.PaxCharge(rs.getBigDecimal(9), (Integer) rs.getObject(10), (Integer) rs.getObject(11))));
                    return null;
                }).list();

        List<PricingRule> rules = new ArrayList<>();
        for (RuleRow row : rows.values()) {
            List<CriterionRow> ruleCriteria = criteria.getOrDefault(row.uid(), List.of());
            // Legacy skipped rules without criteria, and rules whose COUNTRY is empty could not be generated.
            if (ruleCriteria.isEmpty() || row.countries().isEmpty()) {
                continue;
            }
            rules.add(new PricingRule(row.uid(), row.type(), row.startDate(), row.endDate(), row.countries(),
                    row.criteriaLevel(), row.branches(), row.excludeBranches(), row.organizations(),
                    row.excludeOrganizations(), reduce(ruleCriteria, attributes), row.bySegment(), row.adult(),
                    row.child(), row.infant(), segments.getOrDefault(row.uid(), List.of())));
        }
        return List.copyOf(rules);
    }

    /**
     * Legacy {@code createRuleCondition}: for each mapped attribute in order, the first criterion on it (by
     * {@code CRITERIA_ORDER}) is appended; criteria on unmapped attributes are ignored.
     */
    private static List<PricingRule.Criterion> reduce(List<CriterionRow> rows, List<Attribute> attributes) {
        List<PricingRule.Criterion> result = new ArrayList<>();
        for (Attribute attribute : attributes) {
            rows.stream().filter(row -> row.attrUid() != null && row.attrUid() == attribute.uid()).findFirst()
                    .ifPresent(row -> result.add(new PricingRule.Criterion(row.relation() == null ? 0 : row.relation(),
                            attribute.name(), attribute.type(), row.operator(), row.value() == null ? "" : row.value())));
        }
        return List.copyOf(result);
    }

    private static Set<String> csv(String value) {
        if (value == null || value.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(value.split(",")).map(String::trim)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static LocalDate date(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.toLocalDate();
    }
}
