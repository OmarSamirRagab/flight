package com.odeysys.admin.report.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.AgencyWalletRequest;
import com.odeysys.admin.report.dto.AgencyWalletRow;
import com.odeysys.admin.report.repository.AgencyWalletRepository;
import com.odeysys.admin.report.repository.AgencyWalletRepository.Wallet;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.ReportScopeRepository;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The agency wallet report (legacy {@code ReportsApplicationServiceImpl.preAgencyWalletReport}, {@code agencyWalletReport},
 * {@code AgencyWalletMapper} and {@code WalletReportExcelBuilder}): legacy's procedure gives the organizations, this
 * class converts their amounts into the chosen currency as legacy did.
 */
@Service
@RequiredArgsConstructor
public class AgencyWalletService {

    static final List<String> HEADERS = List.of("Sr.NO.", "Branch Name ", "Agency Name", "Currency", "Rate Of Change",
            "Agncy code", "Credit Limit", "Credit Terms(Days)", "Current Outstanding", "Top-up Amount", "Days Outstanding",
            "First Transaction Date", "Last Transaction Date", "Is Blocked", "Pending TopUp", "Country Name", "State Name",
            "City Name", "Net Amount");
    static final String NO_RATE = "No available rate of exchange for the selected currency to your local currency";

    private final AgencyWalletRepository repository;
    private final ReportScopeService scopes;
    private final ReportScopeRepository scopeRepository;

    /** One organization in the chosen currency (legacy's {@code ReportBean}). */
    record Line(String branchName, String name, String currencyName, double rate, String code, double creditLimit,
                int creditTerms, double outstanding, double topUpBalance, int daysOutstanding, LocalDateTime firstTransaction,
                LocalDateTime lastTransaction, Boolean blocked, double pendingTopUp, String countryName, String stateName,
                String cityName, BigDecimal netAmount) {
    }

    /** Every organization when size or page is missing or below 1, as legacy; otherwise that page (from 1). */
    public PaginatedResponse<AgencyWalletRow> search(AdminSessionUser user, AgencyWalletRequest request, Integer page,
                                                     Integer size) {
        List<Line> lines = lines(user, request);
        List<Line> shown = lines;
        if (page != null && size != null && page > 0 && size > 0) {
            int from = (int) Math.min((long) (page - 1) * size, lines.size());
            shown = lines.subList(from, Math.min(from + size, lines.size()));
        }
        List<AgencyWalletRow> rows = new ArrayList<>();
        for (int i = 0; i < shown.size(); i++) {
            rows.add(row(i + 1, shown.get(i)));
        }
        // legacy counted with another query, which could disagree with the rows
        return new PaginatedResponse<>(rows, lines.size());
    }

    /** Every organization, in legacy's "Wallet Report" sheet (legacy failed with 500 when there was none). */
    public LegacyXls excel(AdminSessionUser user, AgencyWalletRequest request) {
        LegacyXls xls = new LegacyXls("Wallet Report", 18).title("Wallet Report ", 14, 3).header(HEADERS);
        int number = 0;
        for (Line line : lines(user, request)) {
            xls.row(Arrays.asList(++number, line.branchName(), line.name(), line.currencyName(),
                    line.rate() == -1.0 ? NO_RATE : line.rate(), line.code(), line.creditLimit(), line.creditTerms(),
                    line.outstanding(), line.topUpBalance(), line.daysOutstanding(), line.firstTransaction(),
                    line.lastTransaction(), Boolean.TRUE.equals(line.blocked()) ? "YES" : "NO", line.pendingTopUp(),
                    line.countryName(), line.stateName(), line.cityName(), line.netAmount().doubleValue()));
        }
        return xls.closingRow(HEADERS.size());
    }

    List<Line> lines(AdminSessionUser user, AgencyWalletRequest request) {
        List<Integer> agencies = request.agencyIds() == null ? List.of() : request.agencyIds();
        ReportOwners owners = scopes.resolve(user, request.branchIds(), agencies);
        ReportCodes codes = ReportCodes.of(scopeRepository, owners);
        if (codes == null) {
            return List.of();
        }
        int currency = request.currencyId();
        // legacy failed with 500 for an unknown currency
        String currencyCode = repository.findCurrencyCode(currency).orElse(null);
        return repository.run(codes.branches(), codes.agencies(), currency, request.showOutStanding()).stream()
                .map(wallet -> line(wallet, currency, currencyCode)).toList();
    }

    static Line line(Wallet wallet, int currency, String currencyCode) {
        BigDecimal factor = BigDecimal.ONE;
        double rate = 1.0;
        String currencyName = currencyCode;
        if (wallet.localCurrencyId() == null || wallet.localCurrencyId() != currency) {
            rate = wallet.rate() == null ? -1 : wallet.rate();
            if (rate != -1) {
                factor = BigDecimal.valueOf(1 / rate);
            } else {
                currencyName = wallet.currencyCode();
            }
        }
        double creditLimit = converted(wallet.creditLimit(), factor);
        double outstanding = converted(wallet.outstanding(), factor);
        int creditTerms = wallet.creditTerms() == null ? 0 : wallet.creditTerms();
        int days = creditTerms;
        if (wallet.daysToTermsDate() != null && outstanding != 0.0 && creditTerms != 0) {
            if (wallet.daysToTermsDate() >= 0) {
                days = wallet.daysToTermsDate();
            } else {
                days = Double.compare(outstanding, creditLimit) == 0 ? creditTerms : 0;
            }
        }
        String branchName = null;
        String code = wallet.code();
        if (code != null && code.contains("AGN")) {
            branchName = wallet.parentGroup() == null ? null : wallet.parentGroupName();
        } else if (code != null && code.contains("BRN")) {
            branchName = wallet.name();
        }
        BigDecimal net = wallet.netAmount() == null ? BigDecimal.ZERO : wallet.netAmount().multiply(factor);
        return new Line(branchName, wallet.name(), currencyName, rate, code, creditLimit, creditTerms, outstanding,
                converted(wallet.topUpBalance(), factor), days, wallet.firstTransaction(), wallet.lastTransaction(),
                wallet.blocked(), converted(wallet.pendingTopUp(), factor), wallet.countryName(), wallet.stateName(),
                wallet.cityName(), net);
    }

    /** As legacy: the amount times 1 / rate, as a double; a missing amount is 0. */
    private static double converted(BigDecimal amount, BigDecimal factor) {
        return amount == null ? 0.0 : amount.multiply(factor).doubleValue();
    }

    static AgencyWalletRow row(int id, Line line) {
        return new AgencyWalletRow(id, line.branchName(), line.name(), line.currencyName(), line.rate(), line.code(),
                line.blocked(), scaled(line.creditLimit()), scaled(line.outstanding()), line.daysOutstanding(),
                line.creditTerms(), scaled(line.topUpBalance()), scaled(line.pendingTopUp()),
                line.netAmount().setScale(3, RoundingMode.HALF_UP), text(line.firstTransaction()),
                text(line.lastTransaction()), line.countryName(), line.stateName(), line.cityName());
    }

    private static BigDecimal scaled(double amount) {
        return BigDecimal.valueOf(amount).setScale(3, RoundingMode.HALF_UP);
    }

    private static String text(LocalDateTime time) {
        return time == null ? null : Timestamp.valueOf(time).toString();
    }
}
