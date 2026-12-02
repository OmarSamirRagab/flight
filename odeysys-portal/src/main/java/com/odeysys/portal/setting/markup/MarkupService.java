package com.odeysys.portal.setting.markup;

import com.odeysys.common.jdbc.JdbcTimes;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.session.AgentRoles;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.setting.markup.MarkupDtos.AgentMarkup;
import com.odeysys.portal.setting.markup.MarkupDtos.AirlineMarkup;
import com.odeysys.portal.setting.markup.MarkupDtos.AirlineMarkupValue;
import com.odeysys.portal.setting.markup.MarkupDtos.AllAirlinesMarkup;
import com.odeysys.portal.setting.markup.MarkupDtos.MarkupValue;
import com.odeysys.portal.setting.markup.MarkupDtos.UpdateRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Agent markups on airline fares ({@code TT_AGENCY_MARKUP}, {@code PRODUCT_REF_ID} 1 = flight). Port of legacy
 * {@code FinancialPortalServiceImpl}. A markup set for all airlines is stored as one row per airline with STATUS 1;
 * a single-airline override has STATUS 0. Fixed against legacy: every call is limited to staff of the caller's
 * agency (legacy let a {@code markupId} overwrite any agency's row), changes need an agency manager, and the airline
 * name filter is parameterised.
 */
@Service
@RequiredArgsConstructor
public class MarkupService {

    static final String NOT_AUTHORIZED = LegacyErrorModelException.NOT_AUTHORIZED;
    private static final int DEFAULT_MARKUP_TYPE = 1; // percentage
    private static final int DOMESTIC = 0;
    private static final int INTERNATIONAL = 1;
    private static final int BOTH = 2;

    private final JdbcClient jdbc;

    private record MarkupRow(int markupId, int productId, int domInternational, int markupType, int value, int status,
                             Timestamp updated) {
    }

    // ---------------------------------------------------------------- GET airline-markup/search-all

    public List<AgentMarkup> searchAll(PortalSessionUser user, List<Integer> agentIds) {
        List<AgentMarkup> result = new ArrayList<>();
        for (Integer agentId : agentIds) {
            String name = AgentRoles.isPlainAgent(user) && !agentId.equals(user.getUserId())
                    ? null : staffName(user, agentId).orElse(null);
            result.add(new AgentMarkup(agentId, name, new AllAirlinesMarkup(
                    allAirlinesValue(user, agentId, DOMESTIC), allAirlinesValue(user, agentId, INTERNATIONAL))));
        }
        return result;
    }

    /** The first markup row of the type; its value counts only when it was set for all airlines (STATUS 1). */
    private MarkupValue allAirlinesValue(PortalSessionUser user, int agentId, int airlineType) {
        return markups(user, agentId, airlineType).stream().findFirst()
                .map(row -> new MarkupValue(row.markupType(), user.getAgencyCurrency(), row.status() == 1 ? row.value() : 0))
                .orElse(new MarkupValue(DEFAULT_MARKUP_TYPE, user.getAgencyCurrency(), 0));
    }

    // ---------------------------------------------------------------- GET airline-markup/search-each

    public PaginatedResponse<AirlineMarkup> searchEach(PortalSessionUser user, int agentId, int type, String name,
                                                       int page, int size) {
        requireOwnStaff(user, agentId);
        String nameFilter = name == null || name.isBlank() ? "" : " AND AIRLINE_NAME LIKE ?";
        List<Object> params = new ArrayList<>(List.of(type));
        if (!nameFilter.isEmpty()) {
            params.add("%" + name + "%");
        }
        Long total = jdbc.sql("SELECT COUNT(*) FROM TT_TS_AIRLINES WHERE NETWORK_TYPE IN (?, 2)"
                        + " AND APPROVAL_STATUS = 1 AND STATUS = 1" + nameFilter)
                .params(params).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(Math.max(page - 1, 0) * size);
        pageParams.add(size);
        record Airline(int id, String name, String logo) {
        }
        List<Airline> airlines = jdbc.sql("SELECT CONTENT_ID, AIRLINE_NAME, IMAGE_PATH FROM TT_TS_AIRLINES"
                        + " WHERE NETWORK_TYPE IN (?, 2) AND APPROVAL_STATUS = 1 AND STATUS = 1" + nameFilter
                        + " ORDER BY AIRLINE_NAME ASC LIMIT ?, ?")
                .params(pageParams)
                .query((rs, i) -> new Airline(rs.getInt(1), rs.getString(2), rs.getString(3)))
                .list();

        Map<Integer, MarkupRow> byAirline = markups(user, agentId, type).stream()
                .collect(Collectors.toMap(MarkupRow::productId, Function.identity(), (first, other) -> first));
        List<AirlineMarkup> payload = airlines.stream().map(airline -> {
            MarkupRow row = byAirline.get(airline.id());
            AirlineMarkupValue markup = row == null
                    ? new AirlineMarkupValue(null, DEFAULT_MARKUP_TYPE, null, user.getAgencyCurrency(), "", 0)
                    : new AirlineMarkupValue(row.domInternational(), row.markupType(), row.markupId(),
                    user.getAgencyCurrency(), row.updated() == null ? "" : row.updated().toString(), row.value());
            return new AirlineMarkup(airline.id(), airline.name(), airline.logo(), markup);
        }).toList();
        return new PaginatedResponse<>(payload, total == null ? 0 : total);
    }

    private List<MarkupRow> markups(PortalSessionUser user, int agentId, int airlineType) {
        return jdbc.sql("""
                        SELECT MARKUP_ID, PRODUCT_ID, DOM_INTERNATIONAL, MARKUP_TYPE, MARKUP_VALUE, STATUS, UPDATED_DATE
                        FROM TT_AGENCY_MARKUP
                        WHERE AGENCY_ID = ? AND MARKING_FOR = 1 AND CORPORATE_ID = -1 AND AGENT_ID = ? AND DOM_INTERNATIONAL = ?
                        ORDER BY MARKUP_ID""")
                .params(groupId(user), agentId, airlineType)
                .query((rs, i) -> new MarkupRow(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5),
                        rs.getInt(6), JdbcTimes.timestamp(rs, 7)))
                .list();
    }

    // ---------------------------------------------------------------- PATCH /

    @Transactional
    public void update(PortalSessionUser user, UpdateRequest request) {
        AgentRoles.requireAgencyManager(user);
        if (request.agentId() == null || request.type() == null) {
            throw new BadRequestException("agentId and type are required");
        }
        requireOwnStaff(user, request.agentId());
        int airlineType = request.airlineType() == null ? DOMESTIC : request.airlineType();
        int value = request.value() == null ? 0 : request.value();
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());

        if (Boolean.TRUE.equals(request.isAllAirlines()) && request.airlineId() == null) {
            List<Integer> airlines = jdbc.sql("""
                            SELECT CONTENT_ID FROM TT_TS_AIRLINES
                            WHERE NETWORK_TYPE IN (?, ?) AND APPROVAL_STATUS = 1 AND STATUS = 1""")
                    .params(airlineType, BOTH).query(Integer.class).list();
            if (airlines.isEmpty()) {
                return;
            }
            jdbc.sql("""
                            DELETE FROM TT_AGENCY_MARKUP
                            WHERE PRODUCT_REF_ID = 1 AND AGENCY_ID = ? AND DOM_INTERNATIONAL = ? AND AGENT_ID = ?""")
                    .params(groupId(user), airlineType, request.agentId()).update();
            for (Integer airline : airlines) {
                insert(user, request.agentId(), airline, airlineType, request.type(), value, 1, now);
            }
        } else if (request.airlineId() != null && Boolean.FALSE.equals(request.isAllAirlines())) {
            if (request.markupId() == null) {
                insert(user, request.agentId(), request.airlineId(), airlineType, request.type(), value, 0, now);
                return;
            }
            int updated = jdbc.sql("""
                            UPDATE TT_AGENCY_MARKUP
                            SET PRODUCT_ID = ?, DOM_INTERNATIONAL = ?, MARKUP_TYPE = ?, MARKUP_VALUE = ?, STATUS = 0,
                                UPDATED_DATE = ?, USER_ID = ?
                            WHERE MARKUP_ID = ? AND AGENCY_ID = ? AND AGENT_ID = ?""")
                    .params(request.airlineId(), airlineType, request.type(), value, now, user.getUserId(),
                            request.markupId(), groupId(user), request.agentId())
                    .update();
            if (updated == 0) {
                throw LegacyErrorModelException.unauthorized();
            }
            // The agent no longer has one markup for all airlines of this type.
            jdbc.sql("""
                            UPDATE TT_AGENCY_MARKUP SET STATUS = 0
                            WHERE PRODUCT_REF_ID = 1 AND AGENCY_ID = ? AND DOM_INTERNATIONAL = ? AND AGENT_ID = ?""")
                    .params(groupId(user), airlineType, request.agentId()).update();
        }
    }

    private void insert(PortalSessionUser user, int agentId, int airlineId, int airlineType, int markupType, int value,
                        int status, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_AGENCY_MARKUP
                            (USER_ID, CORPORATE_ID, AGENCY_ID, PRODUCT_REF_ID, PRODUCT_ID, MARKING_FOR, MARKUP_TYPE,
                             MARKUP_VALUE, DOM_INTERNATIONAL, CREATED_DATE, UPDATED_DATE, STATUS, AGENT_ID)
                        VALUES (?, -1, ?, 1, ?, 1, ?, ?, ?, ?, ?, ?, ?)""")
                .params(user.getUserId(), groupId(user), airlineId, markupType, value, airlineType, now, now, status,
                        agentId)
                .update();
    }

    // ---------------------------------------------------------------- helpers

    private Optional<String> staffName(PortalSessionUser user, int agentId) {
        return jdbc.sql("""
                        SELECT u.FIRST_NAME FROM TT_TS_AGENT_STAFF s JOIN TT_USER u ON u.USER_ID = s.USER_ID
                        WHERE s.USER_ID = ? AND s.ORGANIZATION_ID = ?""")
                .params(agentId, groupId(user)).query(String.class).optional();
    }

    private void requireOwnStaff(PortalSessionUser user, int agentId) {
        Integer count = jdbc.sql("SELECT COUNT(*) FROM TT_TS_AGENT_STAFF WHERE USER_ID = ? AND ORGANIZATION_ID = ?")
                .params(agentId, groupId(user)).query(Integer.class).single();
        if (count == null || count == 0) {
            throw LegacyErrorModelException.unauthorized();
        }
    }

    private static int groupId(PortalSessionUser user) {
        return Integer.parseInt(user.getAgentId());
    }
}
