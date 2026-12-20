package com.example.application.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import com.example.domain.code.Gender;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.session.SessionIds;
import com.example.domain.session.SessionStore;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22006")
class ReservationLocksTest {
    private static final String SESSION_HASH = SessionIds.hash("session");

    @Test
    @Tag("S-11-001/D-06007/6")
    void requestStopsAtFirstFailedLock() {
        for (LockTarget failed : new LockTarget[] {LockTarget.MEMBER, LockTarget.DEPARTURE, LockTarget.SESSION}) {
            RowLocker locker = mock(RowLocker.class);
            when(locker.lock(any())).thenAnswer(call -> ((LockKey) call.getArgument(0)).target() != failed);
            assertThat(new ReservationLocks(locker).request(1, 2, SESSION_HASH)).isEqualTo(failed);
            if (failed == LockTarget.MEMBER) {
                verify(locker, never()).lock(new LockKey(LockTarget.DEPARTURE, 2));
            }
            if (failed != LockTarget.SESSION) {
                verify(locker, never()).lock(new LockKey(LockTarget.SESSION, SESSION_HASH));
            }
        }
    }

    @Test
    @Tag("S-11-001/D-06007/6")
    void requestAndHoldFollowCommonOrder() {
        RowLocker locker = mock(RowLocker.class);
        when(locker.lock(any())).thenReturn(true);
        ReservationLocks locks = new ReservationLocks(locker);
        assertThat(locks.request(1, 2, SESSION_HASH)).isNull();
        assertThat(locks.hold(3)).isTrue();
        var order = inOrder(locker);
        order.verify(locker).lock(new LockKey(LockTarget.MEMBER, 1));
        order.verify(locker).lock(new LockKey(LockTarget.DEPARTURE, 2));
        order.verify(locker).lock(new LockKey(LockTarget.SESSION, SESSION_HASH));
        order.verify(locker).lock(new LockKey(LockTarget.HOLD, 3));
    }

    @Test
    @Tag("S-11-001/D-06007/2")
    void startLocksAllDeparturesInOrderEvenWhenOneFails() {
        RowLocker locker = mock(RowLocker.class);
        var store = mock(ReservationEntryStore.class);
        var sessions = mock(SessionStore.class);
        when(store.findActiveHold(1)).thenReturn(Optional.of(
            new ReservationEntryStore.ActiveHold(4, 2, 1, 0, SESSION_HASH, Instant.EPOCH, false)));
        when(locker.lock(any())).thenAnswer(call ->
            !new LockKey(LockTarget.DEPARTURE, 2).equals(call.getArgument(0)));

        assertThat(new ReservationLocks(locker).start(1, 3, SESSION_HASH, store, sessions).failed())
            .isEqualTo(LockTarget.DEPARTURE);
        var order = inOrder(locker, store);
        order.verify(locker).lock(new LockKey(LockTarget.MEMBER, 1));
        order.verify(store).findActiveHold(1);
        order.verify(locker).lock(new LockKey(LockTarget.DEPARTURE, 2));
        order.verify(locker).lock(new LockKey(LockTarget.DEPARTURE, 3));
        verify(sessions, never()).lockForRequest(any());
    }

    @Test
    @Tag("S-11-001/D-06007/7")
    void paymentResultAttemptsEveryApplicableLockAndUsesOrderLockResult() {
        var store = mock(ReservationEntryStore.class);
        when(store.findMember(1)).thenReturn(Optional.of(new ReservationEntryStore.Member(
            1, "山田", "太郎", "ヤマダ", "タロウ", LocalDate.of(1990, 1, 1), Gender.MALE,
            "09012345678", "a@example.com", true)));
        RowLocker locker = mock(RowLocker.class);
        when(locker.lock(any())).thenAnswer(call ->
            ((LockKey) call.getArgument(0)).target() == LockTarget.PAYMENT_ORDER);

        assertThat(new ReservationLocks(locker).paymentResult(store, 1, 2, 3L, "order-1")).isTrue();
        var order = inOrder(locker);
        order.verify(locker).lock(new LockKey(LockTarget.MEMBER, 1));
        order.verify(locker).lock(new LockKey(LockTarget.DEPARTURE, 2));
        order.verify(locker).lock(new LockKey(LockTarget.HOLD, 3));
        order.verify(locker).lock(new LockKey(LockTarget.PAYMENT_ORDER, "order-1"));

        RowLocker failedOrder = mock(RowLocker.class);
        assertThat(new ReservationLocks(failedOrder).paymentResult(store, 1, 2, null, "order-1")).isFalse();
        verify(failedOrder, never()).lock(new LockKey(LockTarget.HOLD, 3));
        verify(failedOrder).lock(new LockKey(LockTarget.PAYMENT_ORDER, "order-1"));
    }

    @Test
    @Tag("S-11-001/D-06007/7")
    void paymentResultOmitsMissingMemberAndHold() {
        var store = mock(ReservationEntryStore.class);
        RowLocker locker = mock(RowLocker.class);
        when(locker.lock(any())).thenReturn(true);

        assertThat(new ReservationLocks(locker).paymentResult(store, 1, 2, null, "order-1")).isTrue();
        var order = inOrder(locker);
        order.verify(locker).lock(new LockKey(LockTarget.DEPARTURE, 2));
        order.verify(locker).lock(new LockKey(LockTarget.PAYMENT_ORDER, "order-1"));
        verify(locker, never()).lock(new LockKey(LockTarget.MEMBER, 1));
        verify(locker, never()).lock(new LockKey(LockTarget.HOLD, 3));
    }

    @Test
    @Tag("S-11-001/D-06007/10")
    void accountSearchChecksAvailabilityOnlyAfterSuccessfulLock() {
        var store = mock(ReservationEntryStore.class);
        RowLocker locker = mock(RowLocker.class);
        when(store.availableAccountIds()).thenReturn(List.of(1L, 2L));
        when(locker.lock(new LockKey(LockTarget.VIRTUAL_ACCOUNT, 2))).thenReturn(true);
        when(store.accountAvailable(2)).thenReturn(true);

        assertThat(new ReservationLocks(locker).availableAccount(store)).isEqualTo(2L);
        var order = inOrder(locker, store);
        order.verify(store).availableAccountIds();
        order.verify(locker).lock(new LockKey(LockTarget.VIRTUAL_ACCOUNT, 1));
        order.verify(locker).lock(new LockKey(LockTarget.VIRTUAL_ACCOUNT, 2));
        order.verify(store).accountAvailable(2);
        verify(store, never()).accountAvailable(1);
    }
}
