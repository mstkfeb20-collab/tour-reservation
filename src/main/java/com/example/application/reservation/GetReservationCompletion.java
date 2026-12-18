package com.example.application.reservation;

import com.example.domain.reservation.ReservationEntryStore;

public final class GetReservationCompletion {
    private final ReservationEntryStore store;

    public GetReservationCompletion(ReservationEntryStore store) {
        this.store = store;
    }

    public ReservationEntryStore.Completion get(String reservationNo) {
        return store.findCompletion(reservationNo).orElse(null);
    }
}
