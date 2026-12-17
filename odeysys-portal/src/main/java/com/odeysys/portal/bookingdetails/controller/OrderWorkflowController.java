package com.odeysys.portal.bookingdetails.controller;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.odeysys.common.bookingdetails.service.OrderLockService;
import com.odeysys.common.bookingdetails.service.OrderNotesService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Optional;

/** Request notes and lock of an order; same paths as legacy {@code BookingDetailsControllerV2}. */
@RestController
@RequestMapping("/v2/bookingDetails2")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.portal.booking-details.enabled", havingValue = "true")
public class OrderWorkflowController {

    static final String NOTE_ADDED = "Note Added Successfully..!!!";

    private final OrderNotesService notes;
    private final OrderLockService locks;

    /** @param bookingReferenceNo the admin form sends one value, the portal form a list */
    public record AddNotesRequest(
            @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY) List<String> bookingReferenceNo,
            Integer operationType, Integer contentId, String noteText) {}

    public record UpdateNoteRequest(String bookingReferenceNo, Integer contentId, Integer noteId) {}

    public record LockRequest(String bookingRefId, String orderId) {}

    /** Legacy {@code PnrQueryVoidResponse}. */
    @JsonPropertyOrder({"message", "statusCode", "error"})
    public record NoteResponse(String message, int statusCode, boolean error) {}

    @PostMapping("/add-notes")
    public ResponseEntity<NoteResponse> addNotes(@AuthenticationPrincipal PortalSessionUser user,
                                                 @RequestBody AddNotesRequest request) {
        Optional<String> refusal = notes.add(request.contentId(), request.bookingReferenceNo(),
                request.operationType(), request.noteText(), agent(user));
        return refusal.map(reason -> ResponseEntity.status(409).body(new NoteResponse(reason, 409, true)))
                .orElseGet(() -> ResponseEntity.ok(new NoteResponse(NOTE_ADDED, 200, false)));
    }

    @PatchMapping("/update-notes-status")
    public ResponseEntity<Void> updateNote(@AuthenticationPrincipal PortalSessionUser user,
                                           @RequestBody UpdateNoteRequest request) {
        boolean done = notes.withdraw(request.contentId(), request.noteId(), request.bookingReferenceNo(),
                agent(user));
        return done ? ResponseEntity.ok().build() : ResponseEntity.badRequest().build();
    }

    @PatchMapping("/lockUnLock")
    public OrderLockService.LockResponse lockUnlock(@AuthenticationPrincipal PortalSessionUser user,
                                                    @RequestBody LockRequest request) {
        return locks.toggle(request.orderId(), request.bookingRefId(), user.getUserId(), user.getAgencyCode());
    }

    private static OrderNotesService.Agent agent(PortalSessionUser user) {
        return new OrderNotesService.Agent(user.getUserId(), user.getAgentType(), user.getAgencyCode(),
                user.getCountryId());
    }
}
