package com.example.application.reservation;

import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockSession;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.session.SessionStore;
import java.util.ArrayList;

final class ReservationLocks {
    private final LockSession locks;

    ReservationLocks(RowLocker locker) {
        this.locks = new LockSession(locker);
    }

    Start start(long memberId, long departureId, String sessionHash, ReservationEntryStore store,
                SessionStore sessions) {
        if (!locks.lock(new LockKey(LockTarget.MEMBER, memberId))) {
            return new Start(LockTarget.MEMBER, null, null);
        }
        var existingHold = store.findActiveHold(memberId).orElse(null);
        var departures = new ArrayList<LockKey>();
        departures.add(new LockKey(LockTarget.DEPARTURE, departureId));
        if (existingHold != null) {
            departures.add(new LockKey(LockTarget.DEPARTURE, existingHold.departureId()));
        }
        if (!locks.lockAll(departures).isEmpty()) {
            return new Start(LockTarget.DEPARTURE, existingHold, null);
        }
        var session = sessions.lockForRequest(sessionHash).orElse(null);
        return new Start(session == null ? LockTarget.SESSION : null, existingHold, session);
    }

    record Start(LockTarget failed, ReservationEntryStore.ActiveHold existingHold, SessionStore.LockedSession session) {
    }

    LockTarget request(long memberId, long departureId, String sessionHash) {
        if (!locks.lock(new LockKey(LockTarget.MEMBER, memberId))) {
            return LockTarget.MEMBER;
        }
        if (!locks.lock(new LockKey(LockTarget.DEPARTURE, departureId))) {
            return LockTarget.DEPARTURE;
        }
        if (!locks.lock(new LockKey(LockTarget.SESSION, sessionHash))) {
            return LockTarget.SESSION;
        }
        return null;
    }

    boolean hold(long holdId) {
        return locks.lock(new LockKey(LockTarget.HOLD, holdId));
    }

    boolean paymentOrder(String paymentOrderNo) {
        return locks.lock(new LockKey(LockTarget.PAYMENT_ORDER, paymentOrderNo));
    }

    boolean paymentResult(ReservationEntryStore store, long memberId, long departureId, Long holdId,
                          String paymentOrderNo) {
        if (store.findMember(memberId).isPresent()) {
            locks.lock(new LockKey(LockTarget.MEMBER, memberId));
        }
        locks.lock(new LockKey(LockTarget.DEPARTURE, departureId));
        if (holdId != null) {
            locks.lock(new LockKey(LockTarget.HOLD, holdId));
        }
        return locks.lock(new LockKey(LockTarget.PAYMENT_ORDER, paymentOrderNo));
    }

    Long availableAccount(ReservationEntryStore store) {
        for (long accountId : store.availableAccountIds()) {
            if (locks.lock(new LockKey(LockTarget.VIRTUAL_ACCOUNT, accountId)) && store.accountAvailable(accountId)) {
                return accountId;
            }
        }
        return null;
    }
}
