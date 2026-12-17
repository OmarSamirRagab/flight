package com.odeysys.admin.lookup.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.common.repository.EnumValueRepository;
import com.odeysys.admin.lookup.dto.PaymentModeOption;
import com.odeysys.admin.lookup.dto.UserTypeOption;
import com.odeysys.admin.lookup.repository.PaymentModeRepository;
import com.odeysys.admin.role.repository.RoleRepository;
import com.odeysys.admin.staff.model.UserType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/** Drop-downs of the staff and agency forms. */
@Service
@RequiredArgsConstructor
public class LookupService {

    private static final String USER_TYPE = "USER_TYPE";

    private final EnumValueRepository enumValues;
    private final RoleRepository roles;
    private final PaymentModeRepository paymentModes;

    /** Only the types the logged-in user may give. */
    public List<UserTypeOption> userTypes(AdminSessionUser user) {
        List<Integer> grantable = UserType.grantableBy(user.getUserType());
        return enumValues.findByType(USER_TYPE).stream()
                .filter(type -> grantable.contains(type.code()))
                .map(type -> new UserTypeOption(type.code(), type.value()))
                .toList();
    }

    public List<PaymentModeOption> paymentModes() {
        return paymentModes.findActive();
    }

    /** Active and approved roles, without those that come with a user type. */
    public List<IdName> userRoles() {
        return roles.findUsable().stream()
                .filter(role -> !UserType.FIXED_ROLES.containsValue(role.name()))
                .toList();
    }
}
