package com.example.domain.reservation;

public enum ReservationHold {
    HELD, IN_PAYMENT;

    public static ReservationHold from(boolean inPayment) {
        return inPayment ? IN_PAYMENT : HELD;
    }

    public boolean canRelease() {
        return this == HELD;
    }

    public boolean canStartPayment() {
        return this == HELD;
    }

    public boolean canConfirm() {
        return this == HELD;
    }
}
