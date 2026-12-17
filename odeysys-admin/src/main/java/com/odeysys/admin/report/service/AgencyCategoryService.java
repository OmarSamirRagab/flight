package com.odeysys.admin.report.service;

import com.odeysys.admin.report.dto.AgencyCategory;
import com.odeysys.admin.report.repository.AgencyCategoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/** The categories an agency is assigned to (legacy {@code AgencyAssignmentServiceImpl}); as in legacy, any agency. */
@Service
@RequiredArgsConstructor
public class AgencyCategoryService {

    private final AgencyCategoryRepository repository;

    /** Empty for an unknown or blank code. */
    public List<AgencyCategory> of(String agencyCode) {
        if (agencyCode == null || agencyCode.isBlank()) {
            return List.of();
        }
        return repository.findByAgencies(List.of(agencyCode)).getOrDefault(agencyCode, List.of());
    }
}
