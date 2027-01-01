package com.example.domain.member;

import com.example.domain.code.ReservationStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** 会員退会に必要な会員・予約・共有セッションの永続化ポート。 */
public interface MemberWithdrawalStore {

    Optional<Snapshot> snapshot(long memberId);

    int endActiveSessions(long memberId, String actor);

    boolean deleteMember(long memberId);

    record Snapshot(Member member, List<Reservation> reservations, List<Session> sessions, List<Hold> holds) {
        public Snapshot {
            reservations = List.copyOf(reservations);
            sessions = List.copyOf(sessions);
            holds = List.copyOf(holds);
        }
    }

    record Member(String lastName, String firstName, String email, String passwordHash) {
        public String name() {
            return lastName + " " + firstName;
        }
    }

    record Reservation(long reservationId, long departureId, String reservationNo, ReservationStatus status,
                       LocalDate departureDate, String tourName) {
    }

    record Session(String sessionHash, String status) {
    }

    record Hold(long holdId, long departureId) {
    }
}
