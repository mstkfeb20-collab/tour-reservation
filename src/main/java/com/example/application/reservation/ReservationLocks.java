package com.example.application.reservation;

import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockSession;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import com.example.domain.reservation.ReservationEntryStore;

final class ReservationLocks {
    private final LockSession locks;

    ReservationLocks(RowLocker locker) {
        this.locks = new LockSession(locker);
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

    Long availableAccount(ReservationEntryStore store) {
        for (long accountId : store.availableAccountIds()) {
            if (locks.lock(new LockKey(LockTarget.VIRTUAL_ACCOUNT, accountId)) && store.accountAvailable(accountId)) {
                return accountId;
            }
        }
        return null;
    }
}
