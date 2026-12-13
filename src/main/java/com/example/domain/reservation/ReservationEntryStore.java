package com.example.domain.reservation;

import com.example.domain.code.DepartureStatus;
import com.example.domain.code.Gender;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

/** 予約入力開始に必要な読み書き（実装は infrastructure）。 */
public interface ReservationEntryStore {

    Optional<Member> findMember(long memberId);

    Optional<Departure> findDeparture(long departureId);

    Optional<ActiveHold> findActiveHold(long memberId);

    int availableAccountCount();

    boolean takeSeats(long departureId, int seats, String actor);

    boolean restoreSeats(long departureId, int seats, String actor);

    boolean releaseHold(long reservationHoldId, String actor);

    long createHold(long memberId, long departureId, ReservationParty party, String sessionHash,
                    Instant expiresAt, String actor);

    record Member(long memberId, String lastName, String firstName, String lastNameKana, String firstNameKana,
                  LocalDate birthDate, Gender gender, String phone, String email, boolean active) {
    }

    record Departure(long departureId, String tourName, LocalDate departureDate, int adultPrice, int childPrice,
                     int remainingSeats, DepartureStatus status) {
    }

    record ActiveHold(long reservationHoldId, long departureId, int adultSeats, int childSeats,
                      String sessionHash, Instant expiresAt, boolean inPayment) {
    }
}
