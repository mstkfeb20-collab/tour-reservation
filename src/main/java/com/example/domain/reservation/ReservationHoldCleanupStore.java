package com.example.domain.reservation;

import java.time.Instant;
import java.util.List;

/** J170 が期限切れの仮押さえを選び、残席とともに解放するための永続化ポート。 */
public interface ReservationHoldCleanupStore {

    List<Candidate> findExpired(Instant now);

    boolean releaseIfExpired(long reservationHoldId, Instant now, String actor);

    record Candidate(long reservationHoldId, boolean inPayment) {
    }
}
