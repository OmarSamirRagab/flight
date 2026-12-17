package com.odeysys.admin.lookup.repository;

import com.odeysys.admin.lookup.dto.PaymentModeOption;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class PaymentModeRepository {

    private final JdbcClient jdbc;

    private record Currency(int paymentModeId, String code) {
    }

    public List<PaymentModeOption> findActive() {
        Map<Integer, List<String>> currencies = jdbc.sql("SELECT PAYMENT_MODE_ID, CURRENCY_CODE FROM TT_TS_PAYMENT_MODE_CURRENCY ORDER BY ID")
                .query((rs, i) -> new Currency(rs.getInt(1), rs.getString(2))).list().stream()
                .collect(Collectors.groupingBy(Currency::paymentModeId, Collectors.mapping(Currency::code, Collectors.toList())));
        return jdbc.sql("""
                        SELECT PAYMENT_MODE_ID, PAYMENT_MODE_NAME, THROUGH_PG, SURCHARGE_PERCENT, USAGE_SCOPE, SUPPORTS_ALL_CURRENCIES
                        FROM TT_TS_PAYMENT_MODE WHERE STATUS = 1 ORDER BY PAYMENT_MODE_ID""")
                .query((rs, i) -> {
                    int id = rs.getInt(1);
                    BigDecimal surcharge = rs.getBigDecimal(4);
                    boolean all = rs.getBoolean(6);
                    return new PaymentModeOption(id, rs.getString(2), rs.getInt(3) == 1,
                            surcharge == null ? null : surcharge.doubleValue(),
                            PaymentMode.of(id).filter(PaymentMode::isBank).isPresent(), rs.getObject(5, Integer.class), all,
                            all ? List.of() : currencies.getOrDefault(id, List.of()));
                })
                .list();
    }
}
