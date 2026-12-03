package com.odeysys.portal.setting.markup.repository;

import com.odeysys.common.jdbc.JdbcTimes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** SQL of the agent airline markups ({@code TT_AGENCY_MARKUP}, {@code PRODUCT_REF_ID} 1 = flight). */
@Repository
@RequiredArgsConstructor
public class MarkupRepository {

    private final JdbcClient jdbc;

    public record MarkupRow(int markupId, int productId, int domInternational, int markupType, int value, int status,
                            Timestamp updated) {
    }

    public record AirlineRow(int id, String name, String logo) {
    }

    // ---------------------------------------------------------------- airlines

    private static String nameFilter(String name) {
        return name == null || name.isBlank() ? "" : " AND AIRLINE_NAME LIKE ?";
    }

    private static List<Object> airlineParams(int type, String name) {
        List<Object> params = new ArrayList<>(List.of(type));
        if (!nameFilter(name).isEmpty()) {
            params.add("%" + name + "%");
        }
        return params;
    }

    /** Active airlines of the network type (or both), optionally filtered by name. */
    public Long countAirlines(int type, String name) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_AIRLINES WHERE NETWORK_TYPE IN (?, 2)"
                        + " AND APPROVAL_STATUS = 1 AND STATUS = 1" + nameFilter(name))
                .params(airlineParams(type, name)).query(Long.class).single();
    }

    /** One page of {@link #countAirlines}, by name. */
    public List<AirlineRow> findAirlines(int type, String name, int offset, int size) {
        List<Object> pageParams = new ArrayList<>(airlineParams(type, name));
        pageParams.add(offset);
        pageParams.add(size);
        return jdbc.sql("SELECT CONTENT_ID, AIRLINE_NAME, IMAGE_PATH FROM TT_TS_AIRLINES"
                        + " WHERE NETWORK_TYPE IN (?, 2) AND APPROVAL_STATUS = 1 AND STATUS = 1" + nameFilter(name)
                        + " ORDER BY AIRLINE_NAME ASC LIMIT ?, ?")
                .params(pageParams)
                .query((rs, i) -> new AirlineRow(rs.getInt(1), rs.getString(2), rs.getString(3)))
                .list();
    }

    public List<Integer> findAirlineIds(int airlineType, int both) {
        return jdbc.sql("""
                        SELECT CONTENT_ID FROM TT_TS_AIRLINES
                        WHERE NETWORK_TYPE IN (?, ?) AND APPROVAL_STATUS = 1 AND STATUS = 1""")
                .params(airlineType, both).query(Integer.class).list();
    }

    // ---------------------------------------------------------------- markups

    public List<MarkupRow> findMarkups(int groupId, int agentId, int airlineType) {
        return jdbc.sql("""
                        SELECT MARKUP_ID, PRODUCT_ID, DOM_INTERNATIONAL, MARKUP_TYPE, MARKUP_VALUE, STATUS, UPDATED_DATE
                        FROM TT_AGENCY_MARKUP
                        WHERE AGENCY_ID = ? AND MARKING_FOR = 1 AND CORPORATE_ID = -1 AND AGENT_ID = ? AND DOM_INTERNATIONAL = ?
                        ORDER BY MARKUP_ID""")
                .params(groupId, agentId, airlineType)
                .query((rs, i) -> new MarkupRow(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5),
                        rs.getInt(6), JdbcTimes.timestamp(rs, 7)))
                .list();
    }

    public void deleteMarkups(int groupId, int airlineType, int agentId) {
        jdbc.sql("""
                        DELETE FROM TT_AGENCY_MARKUP
                        WHERE PRODUCT_REF_ID = 1 AND AGENCY_ID = ? AND DOM_INTERNATIONAL = ? AND AGENT_ID = ?""")
                .params(groupId, airlineType, agentId).update();
    }

    /** Updates one markup row of the agent; returns the number of rows updated. */
    public int updateMarkup(Integer airlineId, int airlineType, Integer markupType, int value, Timestamp now,
                            Integer userId, Integer markupId, int groupId, Integer agentId) {
        return jdbc.sql("""
                        UPDATE TT_AGENCY_MARKUP
                        SET PRODUCT_ID = ?, DOM_INTERNATIONAL = ?, MARKUP_TYPE = ?, MARKUP_VALUE = ?, STATUS = 0,
                            UPDATED_DATE = ?, USER_ID = ?
                        WHERE MARKUP_ID = ? AND AGENCY_ID = ? AND AGENT_ID = ?""")
                .params(airlineId, airlineType, markupType, value, now, userId, markupId, groupId, agentId)
                .update();
    }

    /** Marks every markup row of the agent and type as a single-airline one (STATUS 0). */
    public void clearAllAirlinesStatus(int groupId, int airlineType, Integer agentId) {
        jdbc.sql("""
                        UPDATE TT_AGENCY_MARKUP SET STATUS = 0
                        WHERE PRODUCT_REF_ID = 1 AND AGENCY_ID = ? AND DOM_INTERNATIONAL = ? AND AGENT_ID = ?""")
                .params(groupId, airlineType, agentId).update();
    }

    public void insertMarkup(Integer userId, int groupId, int airlineId, int markupType, int value, int airlineType,
                             Timestamp now, int status, int agentId) {
        jdbc.sql("""
                        INSERT INTO TT_AGENCY_MARKUP
                            (USER_ID, CORPORATE_ID, AGENCY_ID, PRODUCT_REF_ID, PRODUCT_ID, MARKING_FOR, MARKUP_TYPE,
                             MARKUP_VALUE, DOM_INTERNATIONAL, CREATED_DATE, UPDATED_DATE, STATUS, AGENT_ID)
                        VALUES (?, -1, ?, 1, ?, 1, ?, ?, ?, ?, ?, ?, ?)""")
                .params(userId, groupId, airlineId, markupType, value, airlineType, now, now, status, agentId)
                .update();
    }

    // ---------------------------------------------------------------- staff

    public Optional<String> findStaffName(int agentId, int groupId) {
        return jdbc.sql("""
                        SELECT u.FIRST_NAME FROM TT_TS_AGENT_STAFF s JOIN TT_USER u ON u.USER_ID = s.USER_ID
                        WHERE s.USER_ID = ? AND s.ORGANIZATION_ID = ?""")
                .params(agentId, groupId).query(String.class).optional();
    }

    public Integer countStaff(int agentId, int groupId) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_AGENT_STAFF WHERE USER_ID = ? AND ORGANIZATION_ID = ?")
                .params(agentId, groupId).query(Integer.class).single();
    }
}
