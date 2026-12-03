package com.odeysys.portal.registration.repository;

import com.odeysys.portal.registration.dto.RegisterRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;

/** SQL of agency self-registration ({@code TT_AGENCY_REGISTER}). */
@Repository
@RequiredArgsConstructor
public class RegistrationRepository {

    private final JdbcClient jdbc;

    /** Registrations with the same data that are not rejected (status 3). */
    public Integer countDuplicates(RegisterRequest request, String[] contact) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM TT_AGENCY_REGISTER
                        WHERE NAME = ? AND COMPANY_NAME = ? AND EMAIL = ? AND PHONE_CODE = ? AND CONTACT_NO = ?
                          AND STATUS NOT IN (3)""")
                .params(request.contactName(), request.name(), request.email(), contact[0], contact[1])
                .query(Integer.class).single();
    }

    /** {@code phone} and {@code contact} are the "code-number" parts of phoneNo and contactNo. */
    public void insert(RegisterRequest request, String[] phone, String[] contact) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        jdbc.sql("""
                        INSERT INTO TT_AGENCY_REGISTER
                            (COMPANY_NAME, NAME, EMAIL, PHONE_CODE_ONE, PHONE_NO_ONE, PHONE_CODE, CONTACT_NO,
                             COUNTRY_ID, STATE_ID, CITY_ID, PO_BOX, POSTAL_CODE, ADDRESS_ONE, ADDRESS_TWO, FAX_NO,
                             COMPNAY_URL, STATUS, CREATION_TIME, LAST_MOD_TIME)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)""")
                .params(request.name(), request.contactName(), request.email(), phone[0], phone[1], contact[0],
                        contact[1], String.valueOf(request.countryId()), String.valueOf(request.stateId()),
                        String.valueOf(request.cityId()), request.postOfficeBox(), request.postalCode(),
                        request.address1(), request.address2(), request.faxNo(), request.companyUrl(), now, now)
                .update();
    }
}
