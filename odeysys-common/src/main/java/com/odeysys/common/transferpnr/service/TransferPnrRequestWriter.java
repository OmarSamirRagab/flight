package com.odeysys.common.transferpnr.service;

import com.odeysys.common.error.legacy.LegacyMessageException;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The writes of transfer requests, each under the booking's row lock so concurrent calls are handled one by one. */
@Service
@RequiredArgsConstructor
public class TransferPnrRequestWriter {

    private final TransferPnrRepository repository;

    /** Saves a pending request unless one is pending for the PNR already (checked again under the lock). */
    @Transactional
    public void send(String bookingRef, String pnr, String fromAgency, String toAgency, int userId) {
        repository.lockBooking(bookingRef);
        if (repository.pendingExists(pnr)) {
            throw LegacyMessageException.conflict(TransferPnrService.MSG_REQUEST_EXISTS);
        }
        repository.insertPending(bookingRef, pnr, fromAgency, toAgency, userId);
    }
}
