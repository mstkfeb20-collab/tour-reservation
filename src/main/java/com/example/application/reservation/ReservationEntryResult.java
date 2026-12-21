package com.example.application.reservation;

import com.example.domain.code.ParticipantType;
import com.example.domain.code.TourType;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.ReservationPrice;
import java.time.Instant;
import java.time.LocalDate;

public sealed interface ReservationEntryResult {

    record Started(long reservationHoldId, long departureId, String tourName, LocalDate departureDate,
                   TourType tourType,
                   int adultPrice, int childPrice,
                   ReservationParty party, ReservationPrice price, MemberView member, boolean bankTransferAvailable,
                   LocalDate paymentDeadline, String bankTransferError, Instant expiresAt)
        implements ReservationEntryResult {
    }

    record Rejected(Reason reason, long departureId) implements ReservationEntryResult {
    }

    record ExistingHold(long requestedDepartureId, ReservationParty party, String tourName, LocalDate departureDate)
        implements ReservationEntryResult {
    }

    enum Reason {
        INVALID_REQUEST,
        MEMBER_UNAVAILABLE,
        SESSION_EXPIRED,
        DEPARTURE_UNAVAILABLE,
        MEMBER_HOLD_EXISTS,
        PAYMENT_IN_PROGRESS,
        SEATS_UNAVAILABLE,
        REQUEST_ALREADY_USED
    }

    record MemberView(long memberId, String lastName, String firstName, String lastNameKana, String firstNameKana,
                      LocalDate birthDate, String gender, String phone, String email,
                      ParticipantType participantType) {
    }
}
