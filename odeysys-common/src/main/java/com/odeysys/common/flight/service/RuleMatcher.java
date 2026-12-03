package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.PricingRule;
import com.odeysys.common.flight.model.RuleFacts;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.Set;

/**
 * Decides whether a {@link PricingRule} applies, with the semantics of the Drools text legacy
 * {@code SimulationRuleService.createRuleCondition} generated:
 * <ul>
 *   <li>criteria are joined by their own {@code &&}/{@code ||} without grouping, so {@code &&} binds tighter;</li>
 *   <li>{@code in} on {@code rbd} is a substring test on the comma-joined booking classes, on lists an element
 *       test, on {@code flightNo} a number test, otherwise the attribute must equal one of the values;</li>
 *   <li>{@code not in} on {@code journeyType} compared a list with strings and was therefore always true;</li>
 *   <li>{@code =} on {@code rbd} is a substring test and on {@code excludeMultiCarrier} means "not equal";</li>
 *   <li>dates compare at day level; blackout criteria exclude every day of their ranges.</li>
 * </ul>
 */
public final class RuleMatcher {

    private static final DateTimeFormatter US_DATE = DateTimeFormatter.ofPattern("MM/dd/yyyy");
    private static final Set<String> CONTAINS_ATTRIBUTES = Set.of("rbd", "airlineType", "journeyType", "fareBasisCode");
    private static final Set<String> NOT_CONTAINS_ATTRIBUTES = Set.of("rbd", "airlineType", "fareBasisCode");
    private static final int DATE = 3;
    private static final int DOUBLE = 6;

    private RuleMatcher() {
    }

    public static boolean matches(PricingRule rule, RuleFacts facts) {
        return whoAndWhen(rule, facts) && condition(rule.criteria(), facts);
    }

    /** The {@code RulesCommonBean} part: validity dates, country, criteria level, branches, agencies. */
    static boolean whoAndWhen(PricingRule rule, RuleFacts facts) {
        LocalDate today = facts.today();
        if (rule.startDate() == null || rule.endDate() == null
                || today.isBefore(rule.startDate()) || today.isAfter(rule.endDate())) {
            return false;
        }
        if (!rule.countries().contains(facts.countryId())) {
            return false;
        }
        if (rule.criteriaLevel() == 2 && facts.agencyId() != null) {
            return false;
        }
        if (!rule.branches().isEmpty() && rule.branches().contains(facts.branchId()) == rule.excludeBranches()) {
            return false;
        }
        if (rule.criteriaLevel() == 3 && facts.agencyId() == null) {
            return false;
        }
        if (!rule.organizations().isEmpty()
                && rule.organizations().contains(facts.agencyId()) == rule.excludeOrganizations()) {
            return false;
        }
        // Level 4 (user groups) compared with a group id that was never set: it never matched.
        return rule.criteriaLevel() != 4;
    }

    /** OR of AND-groups, as an ungrouped {@code a && b || c} chain evaluates. */
    static boolean condition(List<PricingRule.Criterion> criteria, RuleFacts facts) {
        if (criteria.isEmpty()) {
            return true;
        }
        boolean anyGroupTrue = false;
        boolean group = true;
        for (int i = 0; i < criteria.size(); i++) {
            PricingRule.Criterion criterion = criteria.get(i);
            if (i > 0 && criterion.relation() == 1) {
                anyGroupTrue |= group;
                group = true;
            }
            group &= term(criterion, facts);
        }
        return anyGroupTrue || group;
    }

    static boolean term(PricingRule.Criterion c, RuleFacts facts) {
        String name = c.attribute();
        Object fact = facts.get(name);
        String value = c.value().trim();
        if (c.attrType() == DATE) {
            return dateTerm(c, name, fact, value, facts);
        }
        if (c.attrType() == DOUBLE) {
            return switch (c.operator()) {
                case 10 -> {
                    String[] range = value.split("-");
                    yield range.length >= 2 && compare(fact, range[0].trim()) >= 0 && compare(fact, range[1].trim()) <= 0
                            && fact != null;
                }
                case 2 -> equalsValue(fact, value);
                case 3 -> !equalsValue(fact, value);
                default -> ordered(c.operator(), fact, value);
            };
        }
        List<String> values = splitValues(value);
        return switch (c.operator()) {
            case 0 -> in(name, fact, values);
            case 1 -> notIn(name, fact, values);
            case 2 -> {
                if ("rbd".equalsIgnoreCase(name)) {
                    yield fact instanceof String s && s.contains(value);
                }
                if ("excludeMultiCarrier".equalsIgnoreCase(name)) {
                    yield !equalsValue(fact, value);
                }
                yield equalsValue(fact, value);
            }
            case 3 -> "rbd".equalsIgnoreCase(name) ? !(fact instanceof String s && s.contains(value))
                    : !equalsValue(fact, value);
            case 4, 5, 6, 7 -> ordered(c.operator(), fact, value);
            case 8 -> regex(fact, value);
            case 9 -> fact != null && !regex(fact, value);
            default -> false;
        };
    }

    private static boolean in(String name, Object fact, List<String> values) {
        if ("flightNo".equalsIgnoreCase(name)) {
            return values.stream().anyMatch(v -> fact instanceof Collection<?> list && list.contains(parseInt(v)));
        }
        if (CONTAINS_ATTRIBUTES.contains(name)) {
            return values.stream().anyMatch(v -> contains(fact, v));
        }
        // new HashSet(Arrays.asList("v1", ...)).contains(attr): only a String attribute can be found.
        return fact instanceof String s && values.contains(s);
    }

    private static boolean notIn(String name, Object fact, List<String> values) {
        if ("flightNo".equalsIgnoreCase(name)) {
            return values.stream().noneMatch(v -> fact instanceof Collection<?> list && list.contains(parseInt(v)));
        }
        if (NOT_CONTAINS_ATTRIBUTES.contains(name)) {
            return values.stream().noneMatch(v -> contains(fact, v));
        }
        // HashSet of strings "not contains" a non-String (e.g. the journeyType list): always true.
        return !(fact instanceof String s && values.contains(s));
    }

    private static boolean contains(Object fact, String value) {
        if (fact instanceof String s) {
            return s.contains(value);
        }
        return fact instanceof Collection<?> list && list.contains(value);
    }

    private static boolean dateTerm(PricingRule.Criterion c, String name, Object fact, String value, RuleFacts facts) {
        if ("blackoutInboundDate".equalsIgnoreCase(name) || "blackoutOutboundDate".equalsIgnoreCase(name)) {
            Object list = facts.get(name + "List");
            for (LocalDate day : blackoutDays(value)) {
                if (list instanceof Collection<?> days && days.contains(day.toString())) {
                    return false;
                }
            }
            return true;
        }
        LocalDate date = fact instanceof LocalDate d ? d : null;
        if (c.operator() == 10) {
            String[] range = value.split("-");
            if (range.length < 2) {
                return false;
            }
            LocalDate from = parseUsDate(range[0]);
            LocalDate to = parseUsDate(range[1]);
            return date != null && from != null && to != null && !date.isBefore(from) && !date.isAfter(to);
        }
        LocalDate other = parseUsDate(value);
        if (other == null) {
            return false;
        }
        return switch (c.operator()) {
            case 2 -> date != null && date.isEqual(other);
            case 3 -> date == null || !date.isEqual(other);
            case 4 -> date != null && date.isBefore(other);
            case 5 -> date != null && date.isAfter(other);
            case 6 -> date != null && !date.isAfter(other);
            case 7 -> date != null && !date.isBefore(other);
            default -> false;
        };
    }

    /** {@code MM/dd/yyyy-MM/dd/yyyy,MM/dd/yyyy-MM/dd/yyyy}: every day of every range. */
    static List<LocalDate> blackoutDays(String value) {
        List<LocalDate> days = new ArrayList<>();
        for (String range : value.split(",")) {
            String[] parts = range.split("-");
            if (parts.length < 2) {
                continue;
            }
            LocalDate from = parseUsDate(parts[0]);
            LocalDate to = parseUsDate(parts[1]);
            if (from == null || to == null) {
                continue;
            }
            for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
                days.add(day);
            }
        }
        return days;
    }

    private static boolean equalsValue(Object fact, String value) {
        if (fact == null) {
            return false;
        }
        if (fact instanceof Number number && isNumber(value)) {
            return new BigDecimal(number.toString()).compareTo(new BigDecimal(value)) == 0;
        }
        return !(fact instanceof Collection<?>) && fact.toString().equals(value);
    }

    private static boolean ordered(int operator, Object fact, String value) {
        if (fact == null || fact instanceof Collection<?>) {
            return false;
        }
        int compared = compare(fact, value);
        return switch (operator) {
            case 4 -> compared < 0;
            case 5 -> compared > 0;
            case 6 -> compared <= 0;
            case 7 -> compared >= 0;
            default -> false;
        };
    }

    private static int compare(Object fact, String value) {
        if (fact == null) {
            return -1;
        }
        if (fact instanceof Number number && isNumber(value)) {
            return new BigDecimal(number.toString()).compareTo(new BigDecimal(value));
        }
        return fact.toString().compareTo(value);
    }

    private static boolean regex(Object fact, String value) {
        if (!(fact instanceof String s)) {
            return false;
        }
        String pattern = value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")
                ? value.substring(1, value.length() - 1) : value;
        try {
            return Pattern.compile(pattern).matcher(s).matches();
        } catch (PatternSyntaxException e) {
            return false;
        }
    }

    private static List<String> splitValues(String value) {
        return Arrays.stream(value.split(",")).map(String::trim).toList();
    }

    private static Integer parseInt(String value) {
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isNumber(String value) {
        try {
            new BigDecimal(value.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static LocalDate parseUsDate(String value) {
        try {
            return LocalDate.parse(value.trim(), US_DATE);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
