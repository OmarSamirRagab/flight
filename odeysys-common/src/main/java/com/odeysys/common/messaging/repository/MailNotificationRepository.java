package com.odeysys.common.messaging.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;

/** Mail bookkeeping in {@code TT_TS_EMAIL_NOTIFICATION}. */
@Repository
@RequiredArgsConstructor
public class MailNotificationRepository {

    private final JdbcClient jdbc;

    /** Inserts a row and returns its id (0 when the database returned none). */
    public long insert(String subject, String to, String from, String text, int status, String organizationId,
                       int operationType) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_TS_EMAIL_NOTIFICATION
                            (MAIL_SUBJECT, MAIL_TO_ADDRESS, MAIL_FROM_ADDRESS, MAIL_TEXT, MAIL_STATUS, MAIL_INSERT_DATE,
                             ORGANIZATION_ID, EMAIL_OPERATION_TYPE)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(subject, to, from, text, status, Timestamp.valueOf(LocalDateTime.now()), organizationId, operationType)
                .update(keys, "ID");
        Number id = keys.getKey();
        return id == null ? 0 : id.longValue();
    }

    public void updateStatus(long notificationId, int status) {
        jdbc.sql("UPDATE TT_TS_EMAIL_NOTIFICATION SET MAIL_STATUS = ?, MAIL_SEND_DATE = ? WHERE ID = ?")
                .params(status, Timestamp.valueOf(LocalDateTime.now()), notificationId)
                .update();
    }
}
