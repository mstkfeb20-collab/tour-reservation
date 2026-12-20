package com.example.domain.reservation;

import java.time.LocalDate;
import java.util.Objects;

public enum ReservationConfirmationTerms {
    AVAILABLE, SELECTION_CLOSED, CALENDAR_MISSING, DEADLINE_PASSED, NO_ACCOUNT;

    public static ReservationConfirmationTerms evaluate(LocalDate today, LocalDate deadline,
                                                         boolean withinSelectionPeriod, boolean accountAvailable) {
        return evaluate(today, deadline, withinSelectionPeriod, false, accountAvailable);
    }

    public static ReservationConfirmationTerms evaluate(LocalDate today, LocalDate deadline,
                                                         boolean withinSelectionPeriod, boolean calendarMissing,
                                                         boolean accountAvailable) {
        Objects.requireNonNull(today);
        Objects.requireNonNull(deadline);
        if (!withinSelectionPeriod) {
            return SELECTION_CLOSED;
        }
        if (calendarMissing) {
            return CALENDAR_MISSING;
        }
        if (deadline.isBefore(today)) {
            return DEADLINE_PASSED;
        }
        return accountAvailable ? AVAILABLE : NO_ACCOUNT;
    }
}
