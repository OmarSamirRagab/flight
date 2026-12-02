package com.odeysys.portal.auth.session;

import com.odeysys.common.security.SessionUser;
import lombok.Builder;
import lombok.Value;

import java.util.List;

/**
 * The logged-in agent, stored in the HttpSession under {@code LOGGEDIN_USER}. Field names follow legacy
 * {@code com.tt.odeysysportal.login.bean.UserSessionBean}; only what login fills is ported. Add fields here as
 * features that read them are ported.
 */
@Value
@Builder
public class PortalSessionUser implements SessionUser {

    private static final String[] ROLES = {"AGENT"};

    Integer userId;
    int userType;
    String userAlias;
    String email;
    String phoneNumber;
    String agentName;
    /** {@code TT_TS_AGENT_STAFF.POSITION} as a number (0 when missing). */
    int agentType;

    String agentId;
    String agencyId;
    String agencyCode;
    String agencyName;
    String branchId;
    String branchCode;
    String branchName;
    String brandId;
    String countryId;
    String countryCode;
    String agencyCurrency;
    String viewCurrencyCode;
    double viewCurrencyRate;
    /** Currency decimal count from the database ({@code TT_CURRENCY.DECIMAL_COUNT}). */
    int actualDecimalCount;
    int roundUpStatus;
    String mappedAgencyID;
    int bookingFrom;

    /** Agency features ({@code TT_ORGANIZATION.IMPORT_PNR, TRANSFER_PNR, NATIVE_COMMAND_CONSOLE_IS_ENABLED}). */
    boolean importPnr;
    boolean transferPnr;
    boolean nativeCommand;

    /** Products the agency may sell (status and approval both 1). */
    List<Product> products;

    @Override
    public String[] getRoles() {
        return ROLES.clone();
    }

    public record Product(int productId, String productCode) implements java.io.Serializable {
    }
}
