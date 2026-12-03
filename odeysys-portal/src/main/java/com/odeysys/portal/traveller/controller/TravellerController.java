package com.odeysys.portal.traveller.controller;

import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.traveller.dto.StatusRequest;
import com.odeysys.portal.traveller.dto.TravellerDetails;
import com.odeysys.portal.traveller.dto.TravellerRow;
import com.odeysys.portal.traveller.service.TravellerService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Saved travellers; same paths as legacy {@code TravellersDetailsControllerV2}. */
@RestController
@RequestMapping("/v2/travellers-details")
@RequiredArgsConstructor
public class TravellerController {

    private final TravellerService service;

    /** {@code status} -1 = any status. */
    @GetMapping
    public PaginatedResponse<TravellerRow> list(@AuthenticationPrincipal PortalSessionUser user,
                                                @RequestParam(required = false) Integer id,
                                                @RequestParam(required = false) String name,
                                                @RequestParam(required = false) String email,
                                                @RequestParam(required = false) String phoneNo,
                                                @RequestParam(required = false) Integer countryId,
                                                @RequestParam(required = false) Integer page,
                                                @RequestParam(required = false) Integer size,
                                                @RequestParam Integer status) {
        return service.list(user, id, name, email, phoneNo, countryId, page, size, status);
    }

    @GetMapping("/email-exists")
    public boolean emailExists(@AuthenticationPrincipal PortalSessionUser user, @RequestParam String email,
                               @RequestParam String name, @RequestParam(required = false) Integer id) {
        return service.emailExists(user, email, name, id);
    }

    @GetMapping("/{id}")
    public TravellerDetails get(@AuthenticationPrincipal PortalSessionUser user, @PathVariable Integer id) {
        return service.get(user, id);
    }

    @PostMapping
    public ResponseEntity<Void> create(@AuthenticationPrincipal PortalSessionUser user,
                                       @RequestBody TravellerDetails request) {
        service.create(user, request);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @PatchMapping("/{id}")
    public ResponseEntity<Void> update(@AuthenticationPrincipal PortalSessionUser user, @PathVariable Integer id,
                                       @RequestBody TravellerDetails request) {
        service.update(user, id, request);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<Void> changeStatus(@AuthenticationPrincipal PortalSessionUser user, @PathVariable Integer id,
                                             @RequestBody StatusRequest request) {
        service.changeStatus(user, id, request.status());
        return ResponseEntity.noContent().build();
    }
}
