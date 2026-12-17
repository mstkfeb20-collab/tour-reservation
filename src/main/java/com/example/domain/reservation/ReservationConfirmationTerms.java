package com.example.domain.reservation;

import java.time.LocalDate;
import java.util.Objects;

public enum ReservationConfirmationTerms {
    AVAILABLE, SELECTION_CLOSED, DEADLINE_PASSED, NO_ACCOUNT;

    public static ReservationConfirmationTerms evaluate(LocalDate today, LocalDate deadline,
                                                         boolean withinSelectionPeriod, boolean accountAvailable) {
        Objects.requireNonNull(today);
        Objects.requireNonNull(deadline);
        if (!withinSelectionPeriod) {
            return SELECTION_CLOSED;
        }
        if (deadline.isBefore(today)) {
            return DEADLINE_PASSED;
        }
        return accountAvailable ? AVAILABLE : NO_ACCOUNT;
    }
}
