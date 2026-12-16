package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.Note;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.NoteRow;
import com.odeysys.common.user.model.User;

import java.sql.Timestamp;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/** The order's log notes: legacy {@code getBookingDetailsAgentOrderNotesDto}. */
final class BookingNotes {

    private static final int REQUESTED = 0;
    private static final String PNR_NUMBER_NULL = "PNR Number: null";

    private BookingNotes() {
    }

    /** Last modified first; notes never modified come before all others, as the reversed legacy comparator puts them. */
    static List<NoteRow> sorted(List<NoteRow> rows) {
        return rows.stream().sorted(Comparator.comparing(NoteRow::lastModTime,
                Comparator.nullsLast(Comparator.<Timestamp>naturalOrder())).reversed()).toList();
    }

    /** @param airlinePnr airline PNR of the first booking's first journey, "" without one */
    static List<Note> notes(List<NoteRow> sorted, String airlinePnr, Integer userId,
                            Function<Integer, Optional<User>> user) {
        return sorted.stream().map(row -> new Note(row.bookingReferenceNo(), seconds(row.creationTime()),
                row.operationType(), createdByName(row.loggedBy(), user), row.status(), row.agentBookingStatus(),
                row.logSeq(), text(row.noteText(), airlinePnr), 0,
                userId == null ? null : userId.equals(row.loggedBy()) && Objects.equals(row.status(), REQUESTED)))
                .toList();
    }

    private static String createdByName(Integer loggedBy, Function<Integer, Optional<User>> user) {
        if (loggedBy == null || loggedBy == 0) {
            return "System";
        }
        return user.apply(loggedBy)
                .map(u -> u.getFirstName() + " " + (u.getLastName() == null ? "" : u.getLastName())).orElse("-");
    }

    private static String text(String text, String airlinePnr) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return text.contains(PNR_NUMBER_NULL) ? text.replace("null", airlinePnr) : text;
    }

    /** Legacy formatted the time to seconds and parsed it back. */
    private static Date seconds(Timestamp time) {
        return time == null ? null : new Date(Math.floorDiv(time.getTime(), 1000L) * 1000L);
    }
}
