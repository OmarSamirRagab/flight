package com.odeysys.admin.agency.service;

import com.odeysys.admin.agency.dto.AgencySupplier;
import com.odeysys.admin.agency.dto.AgencySupplier.Credential;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository.Pcc;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository.SupplierLink;
import com.odeysys.common.reissue.client.ReissueSuppliers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The flight suppliers and accounts a branch can give to its agencies (legacy {@code getMappingDetailsByOrgId}). */
@Component
@RequiredArgsConstructor
public class BranchSuppliers {

    private static final int SEARCH_PCC = 0;
    private static final int ACTIVE = 1;

    private final AgencyDetailsRepository organizations;

    /**
     * As offered to a new agency: {@code checked} when the supplier is active and works with PCCs or has an active account.
     *
     * @param branchCode organization id of the branch
     */
    public List<AgencySupplier> of(String branchCode) {
        List<Pcc> pccs = organizations.findPccs(branchCode);
        List<Pcc> routePccs = organizations.findRoutePccs(branchCode);
        return organizations.findFlightSuppliers(branchCode).stream().map(link -> supplier(link, pccs, routePccs)).toList();
    }

    private static AgencySupplier supplier(SupplierLink link, List<Pcc> pccs, List<Pcc> routePccs) {
        boolean gds = link.credentialId() == null;
        boolean reissue = ReissueSuppliers.autoReissueAllowed(link.supplierName());
        List<Credential> accounts = gds ? gdsAccounts(link.supplierId(), pccs, routePccs, reissue)
                : List.of(new Credential(link.credentialId(), link.credentialName(), link.credentialStatus(), null, null,
                        null, false, reissue));
        boolean usable = gds || isActive(link.credentialStatus());
        return new AgencySupplier(link.supplierId(), link.supplierName(), gds ? "GDS" : "OTHER", link.description(),
                link.supplierStatus(), null, accounts, false, isActive(link.supplierStatus()) && usable);
    }

    private static boolean isActive(Integer status) {
        return status != null && status == ACTIVE;
    }

    /** An account once, plus a ticketing entry when it only tickets given airlines or routes. */
    private static List<Credential> gdsAccounts(Integer supplierId, List<Pcc> pccs, List<Pcc> routePccs, boolean reissue) {
        Map<Integer, Credential> accounts = new LinkedHashMap<>();
        Set<Integer> ticketing = new HashSet<>();
        for (Pcc pcc : pccs) {
            if (!supplierId.equals(pcc.supplierId())) {
                continue;
            }
            boolean search = pcc.codeType() == SEARCH_PCC;
            if (!search) {
                ticketing.add(pcc.credentialId());
            }
            accounts.putIfAbsent(pcc.credentialId(), new Credential(pcc.credentialId(), pcc.credentialName(),
                    pcc.credentialStatus(), search ? "S" : "T", pcc.managerName() == null ? "" : pcc.managerName(),
                    pcc.description() == null ? "" : pcc.description(), false, reissue));
        }
        List<Credential> all = new ArrayList<>(accounts.values());
        for (Pcc pcc : routePccs) {
            if (supplierId.equals(pcc.supplierId()) && ticketing.add(pcc.credentialId())) {
                all.add(new Credential(pcc.credentialId(), pcc.credentialName(), pcc.credentialStatus(), "T", null, null,
                        false, reissue));
            }
        }
        return all;
    }
}
