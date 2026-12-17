package com.odeysys.admin.agency.service;

import com.odeysys.admin.agency.dto.AgencyDetails;
import com.odeysys.admin.agency.dto.AgencyDetails.CredentialId;
import com.odeysys.admin.agency.dto.AgencyDetails.Document;
import com.odeysys.admin.agency.dto.AgencyDetails.Logo;
import com.odeysys.admin.agency.dto.AgencyDetails.Owner;
import com.odeysys.admin.agency.dto.AgencyDetails.TravelContact;
import com.odeysys.admin.agency.dto.AgencyFinance.PaymentSetting;
import com.odeysys.admin.agency.dto.AgencyFinance.Surcharge;
import com.odeysys.admin.agency.dto.AgencySupplier;
import com.odeysys.admin.agency.dto.AgencySupplier.Credential;
import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository.Contact;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository.Finance;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository.Organization;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository.PaymentOption;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository.Pcc;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository.StoredDocument;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository.SupplierLink;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.reissue.client.ReissueSuppliers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Puts one agency together for the agency form, like legacy {@code AgencyAppServiceImpl.getById}. */
@Service
@RequiredArgsConstructor
public class AgencyDetailsService {

    private static final int CONTRACT = 0;
    private static final int LOGO = 1;
    private static final int BOOKING = 1;
    private static final int TOP_UP = 2;
    private static final int SEARCH_PCC = 0;
    /** Banque Misr and Credit Agricole, the payment modes that take a bank charge. */
    private static final Set<Integer> BANKS = Set.of(14, 16);

    private final AgencyDetailsRepository agencies;

    public AgencyDetails get(AdminSessionUser user, int agencyId) {
        Organization agency = agencies.find(agencyId, AgencyScope.of(user))
                .orElseThrow(() -> new NotFoundException("Agency with id " + agencyId + " not found."));
        String code = agency.code();
        Finance finance = agencies.findFinance(code).orElse(null);
        List<Contact> contacts = agencies.findContacts(code);
        List<StoredDocument> documents = agencies.findDocuments(code);
        return new AgencyDetails(agency.name(), code, agency.branchId(), agency.branchName(), agency.branchCode(),
                agency.countryId(), agency.countryName(), agency.cityId(), agency.cityName(), agency.stateId(),
                agency.stateName(), agency.iata(),
                finance == null || finance.iataNumber() == null ? "" : finance.iataNumber(), agency.zip(), agency.web(),
                agency.fax(), phone(agency.phone()), agency.address1(), agency.address2(), owner(contacts),
                agency.searchResultLimit(), agency.nativeCommand(), agency.autoReissue(), reissueCredentials(code),
                documents.stream().filter(document -> document.type() == CONTRACT)
                        .map(document -> new Document(document.path(), date(document.start()), date(document.end())))
                        .toList(),
                documents.stream().filter(document -> document.type() == LOGO).findFirst()
                        .map(document -> new Logo(document.path())).orElse(null),
                contacts.stream().filter(contact -> Boolean.FALSE.equals(contact.owner()))
                        .map(contact -> new TravelContact(contact.name(), contact.email(), phone(contact.phone())))
                        .toList(),
                agencies.findBankAccounts(code), finance == null ? null : paymentSetting(code, finance),
                agencies.findProductIds(code), suppliers(code, agency.branchCode()), agency.importPnr(),
                agency.transferPnr(), agency.status(), agency.approvalStatus(), agency.legalType(),
                agency.approvalRemarks(), null, agency.category() == null ? "" : agency.category(), agency.refundAllowed(),
                agencies.findBlueScreenCredentialIds(code).stream().map(CredentialId::new).toList());
    }

    private static Owner owner(List<Contact> contacts) {
        return contacts.stream().filter(contact -> Boolean.TRUE.equals(contact.owner())).findFirst()
                .map(contact -> new Owner(contact.name(), contact.email(), phone(contact.phone()))).orElse(null);
    }

    /** {@code <code>-<number>}, or the number alone when there is no code. */
    private static String phone(String stored) {
        return stored == null ? "" : stored.replaceFirst("^-+", "");
    }

    private static String date(LocalDateTime stored) {
        return stored == null ? "" : Timestamp.valueOf(stored).toString();
    }

    private List<CredentialId> reissueCredentials(String code) {
        return agencies.findReissueAccounts(code).stream()
                .filter(account -> ReissueSuppliers.autoReissueAllowed(account.supplierName()))
                .map(account -> new CredentialId(account.credentialId())).toList();
    }

    // ---------------------------------------------------------------- payment

    private PaymentSetting paymentSetting(String code, Finance finance) {
        List<PaymentOption> options = agencies.findPaymentOptions(code);
        return new PaymentSetting(finance.invoiceFrequency(), amount(finance.creditLimit()), amount(finance.topUpLimit()),
                agencies.findTargets(code), finance.creditTerms(), finance.reachingPercentage(), finance.warningPrompt(),
                finance.threshold(), finance.creditAgency(), options.stream().map(PaymentOption::id).toList(),
                usableFor(BOOKING, options), usableFor(TOP_UP, options),
                options.stream().filter(option -> option.id() != null && BANKS.contains(option.id()) && option.surcharge() != null)
                        .map(option -> new Surcharge(option.id(), option.surcharge())).toList());
    }

    private static BigDecimal amount(BigDecimal stored) {
        return (stored == null ? BigDecimal.ZERO : stored).setScale(3, RoundingMode.HALF_UP);
    }

    private static List<Integer> usableFor(int usage, List<PaymentOption> options) {
        int other = usage == BOOKING ? TOP_UP : BOOKING;
        return options.stream().filter(option -> option.usage() == null || option.usage() != other)
                .map(PaymentOption::id).toList();
    }

    // ---------------------------------------------------------------- suppliers

    /** The suppliers and accounts of the branch, with what the agency uses of them. */
    private List<AgencySupplier> suppliers(String code, String branchCode) {
        if (branchCode == null) {
            return List.of();
        }
        Set<Integer> used = agencies.findFlightSuppliers(code).stream().map(SupplierLink::supplierId)
                .collect(Collectors.toSet());
        Map<Integer, Pcc> usedAccounts = agencies.findPccs(code).stream()
                .collect(Collectors.toMap(Pcc::credentialId, pcc -> pcc, (first, second) -> first));
        List<Pcc> branchPccs = agencies.findPccs(branchCode);
        List<Pcc> branchRoutePccs = agencies.findRoutePccs(branchCode);
        return agencies.findFlightSuppliers(branchCode).stream().map(link -> {
            boolean gds = link.credentialId() == null;
            boolean reissue = ReissueSuppliers.autoReissueAllowed(link.supplierName());
            List<Credential> accounts = gds ? gdsAccounts(link.supplierId(), branchPccs, branchRoutePccs, reissue)
                    : List.of(new Credential(link.credentialId(), link.credentialName(), link.credentialStatus(), null, null,
                            null, false, reissue));
            return new AgencySupplier(link.supplierId(), link.supplierName(), gds ? "GDS" : "OTHER", link.description(),
                    link.supplierStatus(),
                    accounts.stream().map(Credential::credentialId).filter(usedAccounts::containsKey).distinct().sorted()
                            .toList(),
                    accounts.stream().map(account -> asUsed(account, usedAccounts.get(account.credentialId()))).toList(),
                    false, used.contains(link.supplierId()));
        }).toList();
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

    /** The agency has its own manager and description for an account it uses. */
    private static Credential asUsed(Credential account, Pcc used) {
        return used == null ? account : new Credential(account.credentialId(), account.credentialName(),
                account.credentialStatus(), account.credentialType(), used.managerName(), used.description(), false,
                account.autoReissueAllowed());
    }
}
