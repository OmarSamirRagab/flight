package com.odeysys.common.otp.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * OTP delivery data: the user's country ({@code TT_COUNTRY}), the messaging channels allowed for it
 * ({@code MESSAGING_SERVICE_CHANNELS*}) and the delivery log ({@code MESSAGING_SERVICE_PROVIDER_LOGGING}).
 */
@Repository
@RequiredArgsConstructor
public class OtpRepository {

    private final JdbcClient jdbc;

    public Optional<Integer> countryIdByPhoneCode(String phoneCode) {
        return jdbc.sql("SELECT COUNTRY_ID FROM TT_COUNTRY WHERE PHONE_CODE = ? LIMIT 1")
                .param(phoneCode)
                .query(Integer.class)
                .optional();
    }

    /** Active channels with no country restriction, allowed for the country, or not blocked for it. */
    public List<Integer> availableChannelIds(Integer countryId) {
        return jdbc.sql("""
                        SELECT Id FROM MESSAGING_SERVICE_CHANNELS
                        WHERE HAS_ALLOWED_COUNTRIES = 0 AND HAS_BLOCKED_COUNTRIES = 0 AND IS_ACTIVE = 1
                        UNION
                        SELECT MSC.Id FROM MESSAGING_SERVICE_CHANNELS MSC
                        INNER JOIN MESSAGING_SERVICE_CHANNELS_COUNTRIES MSCC
                                ON MSC.Id = MSCC.CHANNEL_ID AND MSC.HAS_ALLOWED_COUNTRIES = 1
                        WHERE MSC.IS_ACTIVE = 1 AND MSCC.COUNTRY_ID = ?
                        UNION
                        SELECT MSC.Id FROM MESSAGING_SERVICE_CHANNELS MSC
                        INNER JOIN MESSAGING_SERVICE_CHANNELS_COUNTRIES MSCC
                                ON MSC.Id = MSCC.CHANNEL_ID AND MSC.HAS_BLOCKED_COUNTRIES = 1
                        WHERE MSC.IS_ACTIVE = 1
                          AND MSC.Id NOT IN (SELECT a.CHANNEL_ID FROM MESSAGING_SERVICE_CHANNELS_COUNTRIES a
                                             WHERE a.COUNTRY_ID = ?)""")
                .params(countryId, countryId)
                .query(Integer.class)
                .list();
    }

    public Optional<Integer> ndcMessagingId(int channelCode) {
        return jdbc.sql("SELECT NDC_MESSAGING_ID FROM MESSAGING_SERVICE_CHANNELS WHERE Id = ?")
                .param(channelCode)
                .query(Integer.class)
                .optional();
    }

    public void logDelivery(int userId, String code, int channelCode, int status, String errorMessage) {
        jdbc.sql("""
                        INSERT INTO MESSAGING_SERVICE_PROVIDER_LOGGING
                            (USER_ID, OTP_CODE, CHANNEL_ID, STATUS, ERROR_MSG, CREATION_TIME)
                        VALUES (?, ?, ?, ?, ?, ?)""")
                .params(userId, code, channelCode, status, errorMessage, Timestamp.valueOf(LocalDateTime.now()))
                .update();
    }
}
