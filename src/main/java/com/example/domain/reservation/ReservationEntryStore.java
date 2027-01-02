package com.example.domain.reservation;

import com.example.domain.code.DepartureStatus;
import com.example.domain.code.Gender;
import com.example.domain.code.PaymentMethod;
import com.example.domain.code.TourType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** 予約入力開始に必要な読み書き（実装は infrastructure）。 */
public interface ReservationEntryStore {

    Optional<Member> findMember(long memberId);

    Optional<Departure> findDeparture(long departureId);

    Optional<ActiveHold> findActiveHold(long memberId);

    Optional<ActiveHold> findActiveHoldById(long reservationHoldId);

    int availableAccountCount();

    List<Long> availableAccountIds();

    boolean accountAvailable(long virtualAccountId);

    Optional<Reservation> createReservation(String reservationNo, long memberId, long departureId,
                                             ReservationParty party, ReservationQuote quote, ReservationContact contact,
                                             PaymentMethod paymentMethod, LocalDate paymentDueDate, String actor);

    void createParticipants(long reservationId, List<Participant> participants, String actor);

    void createUnpaidPayment(long reservationId, int amount, String actor);

    void createPaidCardPayment(long reservationId, int amount, String paymentOrderNo, String cardPaymentNo,
                               Instant confirmedAt, String actor);

    boolean assignVirtualAccount(long virtualAccountId, long reservationId, Instant assignedAt, String actor);

    boolean convertHold(long reservationHoldId, String actor);

    boolean convertPaymentHold(long reservationHoldId, String actor);

    boolean setHoldInPayment(long reservationHoldId, boolean inPayment, String actor);

    boolean releaseHoldAndRestoreSeats(long reservationHoldId, long departureId, int seats, String actor);

    Optional<Completion> findCompletion(String reservationNo);

    boolean takeSeats(long departureId, int seats, String actor);

    boolean restoreSeats(long departureId, int seats, String actor);

    boolean releaseHold(long reservationHoldId, String actor);

    long createHold(long memberId, long departureId, ReservationParty party, String sessionHash,
                    Instant expiresAt, String actor);

    record Member(long memberId, String lastName, String firstName, String lastNameKana, String firstNameKana,
                  LocalDate birthDate, Gender gender, String phone, String email, boolean active) {
    }

    record Departure(long departureId, String tourName, LocalDate departureDate, int adultPrice, int childPrice,
                     int remainingSeats, DepartureStatus status, TourType tourType) {
    }

    record ActiveHold(long reservationHoldId, long departureId, int adultSeats, int childSeats,
                      String sessionHash, Instant expiresAt, boolean inPayment) {
    }

    record Reservation(long reservationId, String reservationNo) {
    }

    record Participant(int order, com.example.domain.code.ParticipantType type, String lastName, String firstName,
                       String lastNameKana, String firstNameKana, Gender gender, LocalDate birthDate) {
    }

    record Completion(long memberId, String reservationNo, String tourName, LocalDate departureDate, int totalPrice,
                      PaymentMethod paymentMethod, LocalDate paymentDueDate, String accountNumber,
                      boolean confirmationEmailSent, int exclusivePrice, int taxAmount, BigDecimal taxRate) {
        public String taxPercent() {
            return taxRate.movePointRight(2).stripTrailingZeros().toPlainString();
        }
    }
}
