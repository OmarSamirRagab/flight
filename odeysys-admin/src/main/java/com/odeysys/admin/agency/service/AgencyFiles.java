package com.odeysys.admin.agency.service;

import com.odeysys.admin.agency.dto.AgencyRequest;
import com.odeysys.admin.agency.dto.AgencyRequest.Document;
import com.odeysys.admin.agency.model.AgencyForm.StoredFile;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.file.AttachmentStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The contracts and logo of an agency: {@code /fstore/org/<branch>/<yyyy>/<MM>/<agency>/<file name>}. */
@Component
@RequiredArgsConstructor
public class AgencyFiles {

    static final String DOCUMENT_TYPE = "This file type is not supported. Please use one of: pdf, doc, docx, webp, jpg, jpeg, png.";
    static final String LOGO_TYPE = "This logo type is not supported. Please use one of: gif, png, jpg, jpeg, webp.";
    static final String UNKNOWN_FILE = "File not found at path: ";

    private static final int CONTRACT = 0;
    private static final int LOGO = 1;
    private static final Set<String> DOCUMENT_EXTENSIONS = Set.of("pdf", "doc", "docx", "webp", "jpg", "jpeg", "png");
    private static final Set<String> LOGO_EXTENSIONS = Set.of("gif", "png", "jpg", "jpeg", "webp");
    private static final int MAX_DIRECTORY_LENGTH = 60;

    private final AttachmentStore attachments;

    /** Uploads are stored; files the agency already has ({@code existing} paths) stay where they are. */
    public List<StoredFile> store(AgencyRequest request, String branchName, Set<String> existing) {
        List<Document> documents = request.documents() == null ? List.of() : request.documents();
        String logo = request.logo() == null ? null : request.logo().logoId();
        documents.forEach(document -> check(document.docId(), existing, DOCUMENT_EXTENSIONS, DOCUMENT_TYPE));
        if (logo != null) {
            check(logo, existing, LOGO_EXTENSIONS, LOGO_TYPE);
        }
        List<StoredFile> stored = new ArrayList<>();
        for (Document document : documents) {
            stored.add(new StoredFile(CONTRACT, path(document.docId(), existing, branchName, request.name()),
                    document.startDate(), document.endDate()));
        }
        if (logo != null) {
            stored.add(new StoredFile(LOGO, path(logo, existing, branchName, request.name()), null, null));
        }
        return stored;
    }

    private void check(String reference, Set<String> existing, Set<String> extensions, String message) {
        if (existing.contains(reference)) {
            return;
        }
        if (!AttachmentStore.isUpload(reference)) {
            throw new BadRequestException(UNKNOWN_FILE + reference);
        }
        String name = attachments.originalName(reference);
        if (!extensions.contains(name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT))) {
            throw new BadRequestException(message);
        }
    }

    private String path(String reference, Set<String> existing, String branchName, String agencyName) {
        return existing.contains(reference) ? reference
                : attachments.store(reference, directory(branchName), directory(agencyName));
    }

    /** A name as one directory: no separators, no leading dots, not too long. */
    private static String directory(String name) {
        String clean = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").replaceAll("^[. ]+", "");
        clean = clean.substring(0, Math.min(clean.length(), MAX_DIRECTORY_LENGTH)).replaceAll("[. ]+$", "");
        return clean.isEmpty() ? "_" : clean;
    }
}
