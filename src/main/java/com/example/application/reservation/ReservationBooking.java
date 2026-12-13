package com.example.application.reservation;

import com.example.domain.code.Gender;
import com.example.domain.code.ParticipantType;
import com.example.domain.reservation.ReservationContact;
import com.example.domain.reservation.ReservationParty;
import java.time.LocalDate;
import java.util.List;

public record ReservationBooking(long reservationHoldId, long departureId, ReservationParty party,
                                 ReservationContact contact, LocalDate confirmedPaymentDeadline,
                                 List<Participant> participants) {

    public ReservationBooking {
        if (reservationHoldId < 1 || departureId < 1 || party == null || contact == null
            || confirmedPaymentDeadline == null || participants == null) {
            throw new IllegalArgumentException("予約確認内容が正しくありません");
        }
        participants = List.copyOf(participants);
        if (participants.size() != party.totalParticipants()) {
            throw new IllegalArgumentException("参加者数が人数と一致しません");
        }
    }

    public record Participant(int order, ParticipantType type, String lastName, String firstName, String lastNameKana,
                              String firstNameKana, Gender gender, LocalDate birthDate) {
        public Participant {
            if (order < 1 || type == null || lastName == null || firstName == null || lastNameKana == null
                || firstNameKana == null || gender == null || birthDate == null) {
                throw new IllegalArgumentException("参加者情報が正しくありません");
            }
        }
    }
}
