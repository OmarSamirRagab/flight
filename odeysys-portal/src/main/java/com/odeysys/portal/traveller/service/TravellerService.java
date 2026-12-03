package com.odeysys.portal.traveller.service;

import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.AgentRoles;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.file.service.AttachmentStore;
import com.odeysys.portal.lookup.model.Country;
import com.odeysys.portal.lookup.service.CountryNames;
import com.odeysys.portal.traveller.dto.IqamaDetails;
import com.odeysys.portal.traveller.dto.NationalIdDetails;
import com.odeysys.portal.traveller.dto.PassportDetails;
import com.odeysys.portal.traveller.dto.PersonalDetails;
import com.odeysys.portal.traveller.dto.TravellerDetails;
import com.odeysys.portal.traveller.dto.TravellerRow;
import com.odeysys.portal.traveller.repository.TravellerRepository;
import com.odeysys.portal.traveller.repository.TravellerRepository.Fields;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Saved travellers of an agency branch ({@code TT_TS_PAX}). Port of legacy {@code TravellerDetailsAppServiceImpl} /
 * {@code PaxService}. Fixed against legacy: filters are bound parameters (legacy concatenated them into HQL, which let
 * a search return every agency's travellers), every id is checked against the caller's agency (legacy let anyone
 * change any traveller's status), an update keeps the creation data, branch and preferences instead of wiping them,
 * and missing parts of the body give 400 instead of a server error.
 */
@Service
@RequiredArgsConstructor
public class TravellerService {

    static final String INVALID_INPUT = "One or more parameters are invalid or missing.";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final TravellerRepository repository;
    private final CountryNames countryNames;
    private final AttachmentStore attachments;

    // ---------------------------------------------------------------- list

    public PaginatedResponse<TravellerRow> list(PortalSessionUser user, Integer id, String name, String email,
                                                String phoneNo, Integer countryId, Integer page, Integer size,
                                                int status) {
        Long total = repository.countTravellers(user.getAgencyCode(), user.getBranchCode(), id, name, email, phoneNo,
                countryId, status);
        Map<Integer, Country> countries = countryNames.all();
        List<TravellerRow> rows = repository.findTravellers(user.getAgencyCode(), user.getBranchCode(), id, name,
                email, phoneNo, countryId, status, page, size, countries);
        return new PaginatedResponse<>(rows, total == null ? 0 : total);
    }

    // ---------------------------------------------------------------- read

    public TravellerDetails get(PortalSessionUser user, int id) {
        String agencyId = repository.findAgencyId(id)
                .orElseThrow(() -> new BadRequestException(INVALID_INPUT));
        if (!user.getAgencyCode().equals(agencyId)) {
            throw new LegacyErrorModelException(401, AgentRoles.ACCESS_DENIED);
        }
        List<Object[]> docRows = repository.findDocuments(id);
        String doc = docRows.stream().filter(r -> "0".equals(r[0])).map(r -> (String) r[1]).findFirst().orElse(null);
        String img = docRows.stream().filter(r -> "1".equals(r[0])).map(r -> (String) r[1]).findFirst().orElse(null);
        return repository.findDetails(id, doc, img);
    }

    /** Is there a traveller of the branch with this e-mail and first name (other than {@code id})? */
    public boolean emailExists(PortalSessionUser user, String email, String name, Integer id) {
        if (email == null || name == null) {
            return false;
        }
        Integer count = repository.countByEmailAndName(email.trim().toLowerCase(Locale.ROOT),
                name.trim().toLowerCase(Locale.ROOT), user.getAgencyCode(), user.getBranchCode(),
                id == null ? -1 : id);
        return count != null && count > 0;
    }

    // ---------------------------------------------------------------- write

    @Transactional
    public void create(PortalSessionUser user, TravellerDetails request) {
        Fields fields = fields(request);
        int id = repository.nextPaxId();
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        repository.insert(id, fields, user.getAgencyCode(), user.getBranchCode(), String.valueOf(user.getUserId()),
                now);
        saveDocuments(user, id, request.personalDetails());
    }

    @Transactional
    public void update(PortalSessionUser user, int id, TravellerDetails request) {
        get(user, id); // existence and agency check
        Fields fields = fields(request);
        repository.update(fields, String.valueOf(user.getUserId()), Timestamp.valueOf(LocalDateTime.now()), id,
                user.getAgencyCode());
        repository.deleteDocuments(id);
        saveDocuments(user, id, request.personalDetails());
    }

    /** Sets (or, without a status, toggles) the traveller's status. */
    @Transactional
    public void changeStatus(PortalSessionUser user, int id, Integer status) {
        Integer current = repository.findStatus(id, user.getAgencyCode())
                .orElseThrow(() -> new LegacyErrorModelException(401, AgentRoles.ACCESS_DENIED));
        int newStatus = status != null ? status : (Integer.valueOf(1).equals(current) ? 0 : 1);
        repository.updateStatus(newStatus, Timestamp.valueOf(LocalDateTime.now()), String.valueOf(user.getUserId()),
                id, user.getAgencyCode());
    }

    private void saveDocuments(PortalSessionUser user, int paxId, PersonalDetails personal) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        int sequence = 1;
        String[][] documents = {{personal.docId(), "0", "DOC"}, {personal.imgId(), "1", "PHOTO"}};
        for (String[] document : documents) {
            if (document[0] == null || document[0].isBlank()) {
                continue;
            }
            String path = attachments.store(document[0], "pax", String.valueOf(paxId));
            repository.insertDocument(paxId, sequence++, path.substring(path.lastIndexOf('/') + 1), document[1],
                    document[2], path, user.getUserId(), now);
        }
    }

    // ---------------------------------------------------------------- request mapping

    private static Fields fields(TravellerDetails request) {
        PersonalDetails personal = request == null ? null : request.personalDetails();
        if (personal == null || personal.dateOfBirth() == null) {
            throw new BadRequestException(INVALID_INPUT);
        }
        PassportDetails passport = request.passportDetails();
        IqamaDetails iqama = request.iqamaDetails();
        NationalIdDetails nationalId = request.nationalIdDetails();
        String[] mobile = splitPhone(personal.mobileNumber());
        String[] telephone = splitPhone(personal.telephoneNumber());
        return new Fields(personal.title(), personal.firstName(), personal.lastName(), personal.gender(),
                Date.valueOf(parse(personal.dateOfBirth())), personal.email(), mobile[0], mobile[1],
                personal.countryId() == null ? null : String.valueOf(personal.countryId()), telephone[0], telephone[1],
                personal.address(),
                passport == null ? null : passport.passportNumber(),
                passport == null ? null : passport.issuedCountryId(),
                passport == null ? null : timestamp(passport.expiryDate()),
                iqama == null ? null : iqama.iqamaNumber(),
                iqama == null ? null : timestamp(iqama.expiryDate()),
                iqama == null ? null : iqama.issuedCountryId(),
                nationalId == null ? null : nationalId.nationalIdNumber(),
                nationalId == null ? null : timestamp(nationalId.expiryDate()),
                nationalId == null ? null : nationalId.issuedCountryId());
    }

    private static LocalDate parse(String value) {
        try {
            return LocalDate.parse(value, DATE);
        } catch (DateTimeParseException e) {
            throw new BadRequestException(INVALID_INPUT);
        }
    }

    private static Timestamp timestamp(String value) {
        return value == null || value.isBlank() ? null : Timestamp.valueOf(parse(value).atStartOfDay());
    }

    private static String[] splitPhone(String value) {
        if (value == null || value.isBlank()) {
            return new String[]{null, null};
        }
        String[] parts = value.split("-", 2);
        return parts.length == 2 ? parts : new String[]{null, parts[0]};
    }
}
