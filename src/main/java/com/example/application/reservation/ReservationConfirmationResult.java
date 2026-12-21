package com.example.application.reservation;

public sealed interface ReservationConfirmationResult {

    record Completed(String reservationNo) implements ReservationConfirmationResult {
    }

    record TransferUnavailable(String messageId) implements ReservationConfirmationResult {
    }

    record TermsChanged() implements ReservationConfirmationResult {
    }

    record Rejected(Reason reason) implements ReservationConfirmationResult {
    }

    record Cancelled() implements ReservationConfirmationResult {
    }

    record CardPending(String paymentOrderNo) implements ReservationConfirmationResult {
    }

    record CardFailed(String paymentOrderNo) implements ReservationConfirmationResult {
    }

    record CardCancelled() implements ReservationConfirmationResult {
    }

    enum Reason {
        INVALID_REQUEST,
        MEMBER_UNAVAILABLE,
        SESSION_EXPIRED,
        HOLD_UNAVAILABLE,
        PAYMENT_IN_PROGRESS,
        DEPARTURE_UNAVAILABLE,
        BOOKING_CLOSED,
        SEATS_UNAVAILABLE,
        REQUEST_ALREADY_USED,
        RESERVATION_NUMBER_UNAVAILABLE
    }
}
