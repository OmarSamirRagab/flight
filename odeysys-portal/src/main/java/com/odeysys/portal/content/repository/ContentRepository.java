package com.odeysys.portal.content.repository;

import com.odeysys.portal.content.dto.ContentFields;
import com.odeysys.portal.content.dto.PageSection;
import com.odeysys.portal.content.dto.PromotionDto;
import com.odeysys.portal.content.dto.TextSliderDto;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/** Advertisements ({@code TT_ADVERTISEMENTS*}) and CMS page sections ({@code TT_CMS_PAGE_SECTIONS}). */
@Repository
@RequiredArgsConstructor
public class ContentRepository {

    private static final String ALL_COUNTRIES = "-11";
    private static final String ACTIVE_AD = " AND CURRENT_DATE BETWEEN DATE(ad.START_DATE) AND DATE(ad.END_DATE) AND ad.STATUS = 1";

    private static final String SECTION_COLUMNS = """
            SELECT SECTION_ID, SECTION_HEADER, SECTION_SUB_HEADER, SECTION_DESCRIPTION, SECTION_BG_IMAGE,
                   SECTION_ITEMS, SECTION_ORDER
            FROM TT_CMS_PAGE_SECTIONS""";

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;

    // ---------------------------------------------------------------- advertisements

    public List<PromotionDto> findPromotions(int countryId) {
        return jdbc.sql("""
                        SELECT adc.AD_CONTENT FROM TT_ADVERTISEMENTS ad
                        JOIN TT_ADVERTISEMENT_CONTENTS adc ON adc.AD_ID = ad.AD_ID
                        WHERE ad.AD_TYPE = 0
                          AND (EXISTS (SELECT 1 FROM TT_ADVERTISEMENTS_COUNTRIES c WHERE c.AD_ID = ad.AD_ID AND c.COUNTRY_ID = ?)
                               OR NOT EXISTS (SELECT 1 FROM TT_ADVERTISEMENTS_COUNTRIES c WHERE c.AD_ID = ad.AD_ID))"""
                        + ACTIVE_AD)
                .param(countryId)
                .query((rs, i) -> new PromotionDto(rs.getString(1)))
                .list();
    }

    public List<PromotionDto> findLoginPromotions() {
        return jdbc.sql("""
                        SELECT adc.AD_CONTENT FROM TT_ADVERTISEMENTS ad
                        JOIN TT_ADVERTISEMENT_CONTENTS adc ON adc.AD_ID = ad.AD_ID
                        WHERE ad.AD_TYPE = 0 AND ad.IS_SHOWN_ON_DASHBOARD_ONLY = 0""" + ACTIVE_AD)
                .query((rs, i) -> new PromotionDto(rs.getString(1)))
                .list();
    }

    public List<TextSliderDto> findTextSlider(int countryId) {
        return jdbc.sql("""
                        SELECT adc.AD_CONTENT FROM TT_ADVERTISEMENTS ad
                        JOIN TT_ADVERTISEMENT_CONTENTS adc ON adc.AD_ID = ad.AD_ID
                        WHERE ad.AD_TYPE = 1 AND (ad.SYSTEM_TYPE IN (1, 3) OR ad.SYSTEM_TYPE IS NULL)
                          AND (EXISTS (SELECT 1 FROM TT_ADVERTISEMENTS_COUNTRIES c
                                       WHERE c.AD_ID = ad.AD_ID AND (c.COUNTRY_ID = ? OR c.COUNTRY_ID = %s))
                               OR NOT EXISTS (SELECT 1 FROM TT_ADVERTISEMENTS_COUNTRIES c WHERE c.AD_ID = ad.AD_ID))"""
                        .formatted(ALL_COUNTRIES) + ACTIVE_AD)
                .param(countryId)
                .query((rs, i) -> new TextSliderDto(rs.getString(1)))
                .list();
    }

    public List<PromotionDto> findSearchAds(int countryId) {
        return jdbc.sql("""
                        SELECT DISTINCT adc.AD_CONTENT FROM TT_ADVERTISEMENTS ad
                        JOIN TT_ADVERTISEMENT_CONTENTS adc ON adc.AD_ID = ad.AD_ID
                        JOIN TT_ADVERTISEMENTS_COUNTRIES c ON c.AD_ID = ad.AD_ID
                        WHERE ad.AD_TYPE = 2 AND ad.SYSTEM_TYPE IN (1, 3) AND (c.COUNTRY_ID = ? OR c.COUNTRY_ID = %s)"""
                        .formatted(ALL_COUNTRIES) + ACTIVE_AD)
                .param(countryId)
                .query((rs, i) -> new PromotionDto(rs.getString(1)))
                .list();
    }

    // ---------------------------------------------------------------- CMS pages

    /** Sections of a CMS page, in display order. */
    public List<PageSection> findPageSections(int pageId) {
        return jdbc.sql(SECTION_COLUMNS + " WHERE PAGE_ID = ? ORDER BY SECTION_ORDER ASC")
                .param(pageId)
                .query((rs, i) -> section(rs))
                .list();
    }

    public Optional<PageSection> findSection(String sectionId) {
        return jdbc.sql(SECTION_COLUMNS + " WHERE SECTION_ID = ?")
                .param(sectionId)
                .query((rs, i) -> section(rs))
                .optional();
    }

    private PageSection section(ResultSet rs) throws SQLException {
        String items = rs.getString(6);
        JsonNode itemsJson = items == null || items.isBlank() ? null : jsonMapper.readTree(items);
        return new PageSection(rs.getInt(1),
                new ContentFields(rs.getString(2), rs.getString(3), rs.getString(4)),
                rs.getString(5), itemsJson, (Integer) rs.getObject(7, Integer.class));
    }
}
