package com.odeysys.portal.setting.markup.service;

import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.AgentRoles;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.setting.markup.dto.AgentMarkup;
import com.odeysys.portal.setting.markup.dto.AirlineMarkup;
import com.odeysys.portal.setting.markup.dto.AirlineMarkupValue;
import com.odeysys.portal.setting.markup.dto.AllAirlinesMarkup;
import com.odeysys.portal.setting.markup.dto.MarkupValue;
import com.odeysys.portal.setting.markup.dto.UpdateRequest;
import com.odeysys.portal.setting.markup.repository.MarkupRepository;
import com.odeysys.portal.setting.markup.repository.MarkupRepository.AirlineRow;
import com.odeysys.portal.setting.markup.repository.MarkupRepository.MarkupRow;
import lombok.RequiredArgsConstructor;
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
 * name filter is parameterised. Airline type: 0 domestic, 1 international, 2 both. Markup type: 0 amount,
 * 1 percentage.
 */
@Service
@RequiredArgsConstructor
public class MarkupService {

    static final String NOT_AUTHORIZED = LegacyErrorModelException.NOT_AUTHORIZED;
    private static final int DEFAULT_MARKUP_TYPE = 1; // percentage
    private static final int DOMESTIC = 0;
    private static final int INTERNATIONAL = 1;
    private static final int BOTH = 2;

    private final MarkupRepository repository;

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
        Long total = repository.countAirlines(type, name);
        List<AirlineRow> airlines = repository.findAirlines(type, name, Math.max(page - 1, 0) * size, size);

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
        return repository.findMarkups(groupId(user), agentId, airlineType);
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
            List<Integer> airlines = repository.findAirlineIds(airlineType, BOTH);
            if (airlines.isEmpty()) {
                return;
            }
            repository.deleteMarkups(groupId(user), airlineType, request.agentId());
            for (Integer airline : airlines) {
                insert(user, request.agentId(), airline, airlineType, request.type(), value, 1, now);
            }
        } else if (request.airlineId() != null && Boolean.FALSE.equals(request.isAllAirlines())) {
            if (request.markupId() == null) {
                insert(user, request.agentId(), request.airlineId(), airlineType, request.type(), value, 0, now);
                return;
            }
            int updated = repository.updateMarkup(request.airlineId(), airlineType, request.type(), value, now,
                    user.getUserId(), request.markupId(), groupId(user), request.agentId());
            if (updated == 0) {
                throw LegacyErrorModelException.unauthorized();
            }
            // The agent no longer has one markup for all airlines of this type.
            repository.clearAllAirlinesStatus(groupId(user), airlineType, request.agentId());
        }
    }

    private void insert(PortalSessionUser user, int agentId, int airlineId, int airlineType, int markupType, int value,
                        int status, Timestamp now) {
        repository.insertMarkup(user.getUserId(), groupId(user), airlineId, markupType, value, airlineType, now,
                status, agentId);
    }

    // ---------------------------------------------------------------- helpers

    private Optional<String> staffName(PortalSessionUser user, int agentId) {
        return repository.findStaffName(agentId, groupId(user));
    }

    private void requireOwnStaff(PortalSessionUser user, int agentId) {
        Integer count = repository.countStaff(agentId, groupId(user));
        if (count == null || count == 0) {
            throw LegacyErrorModelException.unauthorized();
        }
    }

    private static int groupId(PortalSessionUser user) {
        return Integer.parseInt(user.getAgentId());
    }
}
