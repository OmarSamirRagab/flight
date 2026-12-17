package com.odeysys.admin.report.service;

import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.SyncPnrRequest;
import com.odeysys.admin.report.dto.SyncPnrRow;
import com.odeysys.admin.report.repository.SyncPnrRepository;
import com.odeysys.admin.report.repository.SyncPnrRepository.SyncRaw;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.util.Arrays;
import java.util.List;

/**
 * The sync PNR report and its spreadsheet (legacy {@code ReportsApplicationServiceImpl.preSearchSyncPnrReport} and
 * {@code SyncPNRReportExcelBuilder}). As in legacy it is not limited to the user's branches.
 */
@Service
@RequiredArgsConstructor
public class SyncPnrService {

    private final SyncPnrRepository repository;

    /** Pages count from 1; without a page every row comes back, and a page without size holds 10 rows, as legacy. */
    public PaginatedResponse<SyncPnrRow> search(SyncPnrRequest request, Integer page, Integer size) {
        Page part = Page.of(page == null ? 0 : page, size == null || size <= 0 ? 10 : size);
        List<SyncPnrRow> rows = repository.find(request, part).stream()
                .map(raw -> new SyncPnrRow(raw.orderId(), raw.bookingRef(), raw.syncCount(), raw.pnr(), text(raw.synced()),
                        raw.pccId(), raw.userName()))
                .toList();
        return new PaginatedResponse<>(rows, repository.count(request));
    }

    /** Every sync, whatever page was asked for. */
    public LegacyXls excel(SyncPnrRequest request) {
        List<SyncRaw> rows = repository.find(request, Page.of(0, null));
        LegacyXls xls = new LegacyXls("Sync. PNR Report", 18).title(" Sync. PNR Report ", 14, 3);
        if (!rows.isEmpty()) {
            xls.header(List.of("Order ID", "FB Booking Ref ID", "Sync. Count", "SP. PNR", "Sync. Date", "Sync. PCC Id", "User",
                    "FB Record Data"));
        }
        for (SyncRaw raw : rows) {
            xls.row(Arrays.asList(raw.orderId(), raw.bookingRef(), raw.syncCount(), raw.pnr(), text(raw.synced()),
                    raw.pccId(), raw.userName(), raw.recordData(), ""));
        }
        return xls;
    }

    private static String text(Timestamp time) {
        return time == null ? null : time.toString();
    }
}
