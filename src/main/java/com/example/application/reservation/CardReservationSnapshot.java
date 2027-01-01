package com.example.application.reservation;

/** 決済注文に保存する予約入力。決済トークンは含めない。 */
public record CardReservationSnapshot(long memberId, ReservationBooking booking,
                                      com.example.domain.reservation.ReservationQuote quote) {
    public CardReservationSnapshot(long memberId, ReservationBooking booking) {
        this(memberId, booking, null);
    }
}
