package com.odeysys.admin.agency.service;

import com.odeysys.admin.agency.dto.AgencyDetails.CredentialId;
import com.odeysys.admin.agency.dto.AgencyFinance.Surcharge;
import com.odeysys.admin.agency.dto.AgencyRequest;
import com.odeysys.admin.agency.dto.AgencyRequest.Document;
import com.odeysys.admin.agency.dto.AgencyRequest.Payment;
import com.odeysys.admin.agency.dto.AgencyRequest.Pccs;
import com.odeysys.admin.agency.dto.AgencyRequest.Supplier;
import com.odeysys.admin.agency.model.AgencyForm;
import com.odeysys.admin.agency.model.AgencyForm.Contact;
import com.odeysys.admin.agency.model.AgencyForm.PaymentOption;
import com.odeysys.admin.agency.model.AgencyForm.Pcc;
import com.odeysys.admin.agency.model.AgencyForm.SupplierLink;
import com.odeysys.admin.agency.repository.AgencyFormRepository;
import com.odeysys.admin.agency.repository.AgencyFormRepository.Account;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.otp.service.ContactFormats;
import com.odeysys.common.reissue.client.ReissueSuppliers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Checks the agency form and turns it into what is stored. Messages are those of legacy where it had one. */
@Component
@RequiredArgsConstructor
public class AgencyFormReader {

    static final String INCOMPLETE = "Please Complete The Required Input Fields";
    static final String INVALID_PHONE = "Invalid phone number format. Expected format: phoneCode-phoneNum";
    static final String INVALID_EMAIL = "Please enter a valid email address.";
    static final String NEGATIVE_AMOUNT = "Limits and terms cannot be negative.";
    static final String INVALID_SURCHARGE = "The bank charge must be a number from 0% to 10%.";
    static final String REISSUE_DUPLICATES = "Auto-reissue credentials must not contain duplicates";
    static final String REISSUE_WITHOUT_ID = "Every auto-reissue credential must have an ID";
    static final String REISSUE_UNKNOWN = "Every auto-reissue credential must exist and be active";
    static final String REISSUE_UNSUPPORTED = "This supplier does not support auto reissue";
    static final String REISSUE_UNMAPPED = "Each auto-reissue credential must be mapped to this organization";
    static final String REISSUE_NONE = "Select at least one eligible credential";

    private static final int SEARCH = 0;
    private static final int TICKETING = 1;
    private static final int BOOKING = 1;
    private static final int TOP_UP = 2;
    private static final int BOTH = 3;
    private static final Set<Integer> BANKS = Set.of(14, 16);
    private static final double MAX_SURCHARGE = 10;

    private final AgencyFormRepository repository;

    /** A new agency also needs its place, documents, logo, sales contact and a payment option. */
    public AgencyForm readNew(AgencyRequest request) {
        requireAll(request.countryId() != 0, request.branchId() != 0, request.stateId() != 0, request.cityId() != 0,
                filled(request.postOffice()), filled(request.address1()), filled(request.phoneNumber()),
                notEmpty(request.documents()), request.logo() != null && filled(request.logo().logoId()),
                notEmpty(request.travelContacts()));
        for (Document document : request.documents()) {
            requireAll(filled(document.docId()), document.startDate() != null, document.endDate() != null);
        }
        Payment payment = request.paymentSetting();
        requireAll(payment != null && payment.invoiceGeneration() != null && payment.topUpLimit() != null
                && (notEmpty(payment.paymentOptionIds()) || notEmpty(payment.bookingPaymentOptionIds())
                || notEmpty(payment.topUpPaymentOptionIds())));
        return read(request);
    }

    public AgencyForm read(AgencyRequest request) {
        Payment payment = request.paymentSetting();
        requireAll(filled(request.name()), request.branchId() != 0, request.agencyOwner() != null,
                payment != null && payment.creditLimit() != null && payment.creditTerm() != null);
        if (negative(payment.creditLimit()) || negative(payment.topUpLimit()) || payment.creditTerm() < 0
                || payment.outstandingThreshold() != null && payment.outstandingThreshold() < 0) {
            throw new BadRequestException(NEGATIVE_AMOUNT);
        }
        if (request.phoneNumber() != null) {
            phone(request.phoneNumber());
        }
        Map<Integer, Account> accounts = repository.findAccounts(accountIds(request)).stream()
                .collect(Collectors.toMap(Account::id, Function.identity()));
        List<SupplierLink> suppliers = suppliers(request);
        List<Pcc> pccs = pccs(request, accounts);
        return new AgencyForm(request, contacts(request),
                orEmpty(request.bankAccounts()).stream().filter(account -> filled(account.accountNumber())).toList(),
                orEmpty(payment.targetDates()).stream().filter(target -> target.target() != null).toList(),
                paymentOptions(payment), distinct(request.productIds()), suppliers, pccs,
                ids(request.blueScreenCredentials()), reissueAccounts(request, accounts));
    }

    // ---------------------------------------------------------------- contacts

    private static List<Contact> contacts(AgencyRequest request) {
        List<Contact> contacts = new ArrayList<>();
        AgencyRequest.Owner owner = request.agencyOwner();
        contacts.add(contact(owner.contactPerson(), owner.email(), owner.phoneNumber()));
        orEmpty(request.travelContacts())
                .forEach(contact -> contacts.add(contact(contact.name(), contact.email(), contact.phoneNumber())));
        return contacts;
    }

    private static Contact contact(String name, String email, String phone) {
        requireAll(filled(name), filled(email), filled(phone));
        if (!ContactFormats.isValidEmail(email.trim())) {
            throw new BadRequestException(INVALID_EMAIL);
        }
        return new Contact(name.trim(), email.trim(), phone(phone));
    }

    private static String phone(String value) {
        String[] parts = value.split("-");
        if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw new BadRequestException(INVALID_PHONE);
        }
        return parts[0].trim() + "-" + parts[1].trim();
    }

    // ---------------------------------------------------------------- payment

    private static List<PaymentOption> paymentOptions(Payment payment) {
        Map<Integer, Double> surcharges = surcharges(payment.paymentOptionSurcharges());
        List<Integer> booking = distinct(payment.bookingPaymentOptionIds());
        List<Integer> topUp = distinct(payment.topUpPaymentOptionIds());
        boolean oneList = payment.bookingPaymentOptionIds() == null && payment.topUpPaymentOptionIds() == null;
        List<Integer> all = oneList ? distinct(payment.paymentOptionIds())
                : Stream.concat(booking.stream(), topUp.stream()).distinct().toList();
        return all.stream().map(id -> new PaymentOption(id,
                oneList || booking.contains(id) && topUp.contains(id) ? BOTH : booking.contains(id) ? BOOKING : TOP_UP,
                surcharges.get(id))).toList();
    }

    private static Map<Integer, Double> surcharges(List<Surcharge> requested) {
        Map<Integer, Double> surcharges = new HashMap<>();
        for (Surcharge surcharge : orEmpty(requested)) {
            if (surcharge.paymentOptionId() == null || surcharge.surchargePercent() == null
                    || !BANKS.contains(surcharge.paymentOptionId())) {
                continue;
            }
            double percent = surcharge.surchargePercent();
            if (!(percent >= 0 && percent <= MAX_SURCHARGE)) {
                throw new BadRequestException(INVALID_SURCHARGE);
            }
            surcharges.put(surcharge.paymentOptionId(), percent);
        }
        return surcharges;
    }

    // ---------------------------------------------------------------- suppliers

    private static List<SupplierLink> suppliers(AgencyRequest request) {
        return orEmpty(request.productAccessDetails()).stream().filter(supplier -> supplier.supplierId() != null)
                .map(supplier -> new SupplierLink(supplier.supplierId(), supplier.credentialId(),
                        supplier.description() == null ? "" : supplier.description()))
                .toList();
    }

    /** GDS accounts are used for searching and, where the supplier is marked as GDS, also for ticketing. */
    private List<Pcc> pccs(AgencyRequest request, Map<Integer, Account> accounts) {
        Set<Integer> gds = repository.findGdsSupplierIds();
        List<Pcc> pccs = new ArrayList<>();
        for (Supplier supplier : orEmpty(request.productAccessDetails())) {
            Pccs requested = supplier.airlineSupplierCredential();
            if (supplier.supplierId() == null || requested == null) {
                continue;
            }
            if (!filled(requested.managerName())) {
                requireAll(!notEmpty(requested.credentialIds()));
                continue;
            }
            for (int id : pccIds(supplier)) {
                Account account = accounts.get(id);
                int supplierId = account == null ? supplier.supplierId() : account.supplierId();
                pccs.add(new Pcc(supplierId, id, SEARCH, requested.managerName(), requested.description()));
                if (gds.contains(supplier.supplierId())) {
                    pccs.add(new Pcc(supplierId, id, TICKETING, requested.managerName(), requested.description()));
                }
            }
        }
        return pccs;
    }

    private static List<Integer> pccIds(Supplier supplier) {
        List<Integer> ids = distinct(supplier.airlineSupplierCredential().credentialIds());
        return ids.isEmpty() && supplier.credentialId() != null ? List.of(supplier.credentialId()) : ids;
    }

    private static Set<Integer> accountIds(AgencyRequest request) {
        Set<Integer> ids = new LinkedHashSet<>();
        for (Supplier supplier : orEmpty(request.productAccessDetails())) {
            if (supplier.airlineSupplierCredential() != null) {
                ids.addAll(pccIds(supplier));
            }
        }
        if (request.autoReissueEnabled()) {
            ids.addAll(ids(request.reissueCredentials()));
        }
        return ids;
    }

    /** Only with auto reissue on; each account must also be one of the suppliers' accounts in the same form. */
    private static List<Integer> reissueAccounts(AgencyRequest request, Map<Integer, Account> accounts) {
        if (!request.autoReissueEnabled()) {
            return List.of();
        }
        List<CredentialId> requested = orEmpty(request.reissueCredentials());
        List<Integer> ids = requested.stream().map(CredentialId::credentialId).filter(Objects::nonNull).toList();
        if (new HashSet<>(ids).size() != ids.size()) {
            throw new BadRequestException(REISSUE_DUPLICATES);
        }
        if (ids.size() != requested.size()) {
            throw new BadRequestException(REISSUE_WITHOUT_ID);
        }
        for (int id : ids) {
            Account account = accounts.get(id);
            if (account == null || !account.active()) {
                throw new BadRequestException(REISSUE_UNKNOWN);
            }
            if (!ReissueSuppliers.autoReissueAllowed(account.supplierName())) {
                throw new BadRequestException(REISSUE_UNSUPPORTED);
            }
            if (!mapped(request, account)) {
                throw new BadRequestException(REISSUE_UNMAPPED);
            }
        }
        if (ids.isEmpty()) {
            throw new BadRequestException(REISSUE_NONE);
        }
        return ids;
    }

    private static boolean mapped(AgencyRequest request, Account account) {
        return orEmpty(request.productAccessDetails()).stream()
                .filter(supplier -> Objects.equals(supplier.supplierId(), account.supplierId()))
                .anyMatch(supplier -> Objects.equals(supplier.credentialId(), account.id())
                        || supplier.airlineSupplierCredential() != null && pccIds(supplier).contains(account.id()));
    }

    // ---------------------------------------------------------------- helpers

    private static void requireAll(boolean... present) {
        for (boolean one : present) {
            if (!one) {
                throw new BadRequestException(INCOMPLETE);
            }
        }
    }

    private static boolean filled(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean negative(BigDecimal amount) {
        return amount != null && amount.signum() < 0;
    }

    private static boolean notEmpty(Collection<?> values) {
        return values != null && values.stream().anyMatch(Objects::nonNull);
    }

    private static <T> List<T> orEmpty(List<T> values) {
        return values == null ? List.of() : values.stream().filter(Objects::nonNull).toList();
    }

    private static List<Integer> distinct(List<Integer> values) {
        return orEmpty(values).stream().distinct().toList();
    }

    private static List<Integer> ids(List<CredentialId> credentials) {
        return distinct(orEmpty(credentials).stream().map(CredentialId::credentialId).toList());
    }
}
