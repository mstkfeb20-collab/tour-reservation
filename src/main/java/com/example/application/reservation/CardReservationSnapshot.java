package com.example.application.reservation;

/** 決済注文に保存する予約入力。決済トークンは含めない。 */
import java.time.Instant;

public record CardReservationSnapshot(long memberId, ReservationBooking booking, Instant sentAt) {
    public CardReservationSnapshot(long memberId, ReservationBooking booking) {
        this(memberId, booking, null);
    }
}
