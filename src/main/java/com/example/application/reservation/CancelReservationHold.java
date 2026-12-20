package com.example.application.reservation;

import com.example.application.session.ReceptionTokens;
import com.example.domain.code.SessionStatus;
import com.example.domain.lock.RowLocker;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationHold;
import com.example.domain.session.SessionIds;
import com.example.domain.session.SessionPolicy;
import com.example.domain.session.SessionStore;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public final class CancelReservationHold {
    public static final String ACTION = "RESERVATION_CANCEL";

    private final ReservationEntryStore store;
    private final SessionStore sessions;
    private final RowLocker locker;
    private final ReceptionTokens receptionTokens;

    public CancelReservationHold(ReservationEntryStore store, SessionStore sessions, RowLocker locker,
                                 ReceptionTokens receptionTokens) {
        this.store = store;
        this.sessions = sessions;
        this.locker = locker;
        this.receptionTokens = receptionTokens;
    }

    public ReservationConfirmationResult cancelHold(String sessionId, long memberId, long holdId,
                                                     String receiptToken) {
        if (sessionId == null || memberId < 1 || holdId < 1) {
            return rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST);
        }
        var result = receptionTokens.execute(sessionId, ACTION, receiptToken,
            () -> cancelInTransaction(sessionId, memberId, holdId));
        return result.orElseGet(() -> rejected(ReservationConfirmationResult.Reason.REQUEST_ALREADY_USED));
    }

    private ReservationConfirmationResult cancelInTransaction(String sessionId, long memberId, long holdId) {
        var initialHold = store.findActiveHold(memberId).orElse(null);
        if (initialHold == null || initialHold.reservationHoldId() != holdId) {
            return rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        String sessionHash = SessionIds.hash(sessionId);
        ReservationLocks locks = new ReservationLocks(locker);
        if (locks.request(memberId, initialHold.departureId(), sessionHash) != null) {
            return rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED);
        }
        SessionStore.LockedSession session = sessions.lockForRequest(sessionHash).orElse(null);
        if (session == null || session.status() != SessionStatus.ACTIVE
            || !Long.valueOf(memberId).equals(session.memberId())
            || SessionPolicy.expiredReason(session.lastActivityAt(), session.createdAt(), session.dbNow()) != null) {
            return rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED);
        }
        if (!locks.hold(holdId)) {
            return rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        var currentHold = store.findActiveHold(memberId).orElse(null);
        if (currentHold == null || currentHold.reservationHoldId() != holdId
            || currentHold.sessionHash() == null
            || !MessageDigest.isEqual(sessionHash.getBytes(StandardCharsets.US_ASCII),
                currentHold.sessionHash().getBytes(StandardCharsets.US_ASCII))) {
            return rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        if (ReservationHold.from(currentHold.inPayment()) == ReservationHold.IN_PAYMENT) {
            return rejected(ReservationConfirmationResult.Reason.PAYMENT_IN_PROGRESS);
        }
        int seats = currentHold.adultSeats() + currentHold.childSeats();
        if (!store.releaseHoldAndRestoreSeats(holdId, currentHold.departureId(), seats, "member:" + memberId)) {
            throw new IllegalStateException("仮押さえの解放と残席の復元を一括実行できませんでした");
        }
        return new ReservationConfirmationResult.Cancelled();
    }

    private static ReservationConfirmationResult rejected(ReservationConfirmationResult.Reason reason) {
        return new ReservationConfirmationResult.Rejected(reason);
    }
}
