package com.example.domain.code;

import java.time.LocalDate;

/** 催行状態（S-15-001/D-05005/1） */
public enum DepartureStatus implements Coded {
    RECRUITING("募集中"), CONFIRMED("催行確定"), DEPARTURE_CANCELLED("催行中止");

    private final String label;

    DepartureStatus(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }

    public boolean acceptsReservations(LocalDate departureDate, LocalDate today, int bookingDaysBeforeDeparture) {
        return this != DEPARTURE_CANCELLED
            && !today.isAfter(departureDate.minusDays(bookingDaysBeforeDeparture));
    }

    public String displayLabel(LocalDate departureDate, LocalDate today, int bookingDaysBeforeDeparture) {
        if (!acceptsReservations(departureDate, today, bookingDaysBeforeDeparture)) {
            return "受付終了";
        }
        return this == RECRUITING ? "受付中" : label();
    }
}
