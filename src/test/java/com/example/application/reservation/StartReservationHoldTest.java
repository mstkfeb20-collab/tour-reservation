package com.example.application.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.application.FakeTransactionBoundary;
import com.example.application.log.AppLogger;
import com.example.application.session.ReceptionTokens;
import com.example.domain.code.DepartureStatus;
import com.example.domain.code.Gender;
import com.example.domain.code.TourType;
import com.example.domain.code.SessionStatus;
import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.ReservationEntryStore.ActiveHold;
import com.example.domain.security.ReceptionTokenStore;
import com.example.domain.session.SessionIds;
import com.example.domain.session.SessionStore;
import com.example.domain.time.BankCalendar;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

@Tag("REQ-22006")
class StartReservationHoldTest {
    private static final String SESSION = "session";
    private static final String TOKEN = "x".repeat(43);
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    @Test
    @Tag("S-11-001/D-06007/6")
    void locksMemberDepartureAndSessionBeforeCreatingHoldAndConsumesTokenLast() {
        var store = mock(ReservationEntryStore.class);
        var sessions = mock(SessionStore.class);
        var locker = mock(RowLocker.class);
        var tokenStore = mock(ReceptionTokenStore.class);
        var tx = new FakeTransactionBoundary();
        var tokens = new ReceptionTokens(tokenStore, tx);
        var parameters = new ReservationParameters(10, 21, 7, 15, 14, 12, 3, 9);
        var clock = Clock.fixed(NOW, ZoneId.of("Asia/Tokyo"));
        var service = new StartReservationHold(store, sessions, tx, locker, tokens, parameters,
            new BankCalendar(date -> false), clock, appLogger());
        var sessionHash = SessionIds.hash(SESSION);
        var member = new ReservationEntryStore.Member(1, "山田", "太郎", "ヤマダ", "タロウ",
            LocalDate.of(1990, 1, 1), Gender.MALE, "09012345678", "a@example.com", true);
        var departure = new ReservationEntryStore.Departure(2, "旅行", TODAY.plusDays(30), 30000, 20000,
            4, DepartureStatus.RECRUITING, TourType.OVERNIGHT);
        when(locker.lock(org.mockito.ArgumentMatchers.any())).thenReturn(true);
        when(tokenStore.consume(anyString(), anyString(), anyString())).thenReturn(true);
        when(sessions.lockForRequest(sessionHash)).thenReturn(Optional.of(new SessionStore.LockedSession(
            sessionHash, 1L, SessionStatus.ACTIVE, NOW, NOW, NOW)));
        when(store.findActiveHold(1)).thenReturn(Optional.empty());
        when(store.findMember(1)).thenReturn(Optional.of(member));
        when(store.findDeparture(2)).thenReturn(Optional.of(departure));
        when(store.takeSeats(2, 1, "member:1")).thenReturn(true);
        when(store.createHold(org.mockito.ArgumentMatchers.eq(1L), org.mockito.ArgumentMatchers.eq(2L),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(sessionHash),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("member:1"))).thenReturn(3L);

        assertThat(service.start(SESSION, 1, 2, new ReservationParty(1, 0, 0), TOKEN, false))
            .isInstanceOf(ReservationEntryResult.Started.class);

        InOrder order = inOrder(locker, sessions, store, tokenStore);
        order.verify(locker).lock(new LockKey(LockTarget.MEMBER, 1));
        order.verify(locker).lock(new LockKey(LockTarget.DEPARTURE, 2));
        order.verify(sessions).lockForRequest(sessionHash);
        order.verify(store).takeSeats(2, 1, "member:1");
        order.verify(store).createHold(org.mockito.ArgumentMatchers.eq(1L), org.mockito.ArgumentMatchers.eq(2L),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(sessionHash),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("member:1"));
        order.verify(tokenStore).consume(anyString(), anyString(), anyString());
    }

    @Test
    @Tag("S-26-006/D-15001/6")
    void locksExistingHoldAfterSessionAndConsumesTokenAfterReplacement() {
        var store = mock(ReservationEntryStore.class);
        var sessions = mock(SessionStore.class);
        var locker = mock(RowLocker.class);
        var tokenStore = mock(ReceptionTokenStore.class);
        var tx = new FakeTransactionBoundary();
        var tokens = new ReceptionTokens(tokenStore, tx);
        var parameters = new ReservationParameters(10, 21, 7, 15, 14, 12, 3, 9);
        var clock = Clock.fixed(NOW, ZoneId.of("Asia/Tokyo"));
        var service = new StartReservationHold(store, sessions, tx, locker, tokens, parameters,
            new BankCalendar(date -> false), clock, appLogger());
        var sessionHash = SessionIds.hash(SESSION);
        var member = new ReservationEntryStore.Member(1, "山田", "太郎", "ヤマダ", "タロウ",
            LocalDate.of(1990, 1, 1), Gender.MALE, "09012345678", "a@example.com", true);
        var departure = new ReservationEntryStore.Departure(2, "旅行", TODAY.plusDays(30), 30000, 20000,
            4, DepartureStatus.RECRUITING, TourType.OVERNIGHT);
        var existingHold = new ActiveHold(4, 2, 1, 0, sessionHash, NOW.plusSeconds(600), false);
        when(locker.lock(org.mockito.ArgumentMatchers.any())).thenReturn(true);
        when(tokenStore.consume(anyString(), anyString(), anyString())).thenReturn(true);
        when(sessions.lockForRequest(sessionHash)).thenReturn(Optional.of(new SessionStore.LockedSession(
            sessionHash, 1L, SessionStatus.ACTIVE, NOW, NOW, NOW)));
        when(store.findActiveHold(1)).thenReturn(Optional.of(existingHold));
        when(store.findMember(1)).thenReturn(Optional.of(member));
        when(store.findDeparture(2)).thenReturn(Optional.of(departure));
        when(store.releaseHold(4, "member:1")).thenReturn(true);
        when(store.restoreSeats(2, 1, "member:1")).thenReturn(true);
        when(store.takeSeats(2, 1, "member:1")).thenReturn(true);
        when(store.createHold(org.mockito.ArgumentMatchers.eq(1L), org.mockito.ArgumentMatchers.eq(2L),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(sessionHash),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("member:1"))).thenReturn(5L);

        assertThat(service.start(SESSION, 1, 2, new ReservationParty(1, 0, 0), TOKEN, true))
            .isInstanceOf(ReservationEntryResult.Started.class);

        InOrder order = inOrder(locker, sessions, store, tokenStore);
        order.verify(locker).lock(new LockKey(LockTarget.MEMBER, 1));
        order.verify(store).findActiveHold(1);
        order.verify(locker).lock(new LockKey(LockTarget.DEPARTURE, 2));
        order.verify(sessions).lockForRequest(sessionHash);
        order.verify(locker).lock(new LockKey(LockTarget.HOLD, 4));
        order.verify(store).releaseHold(4, "member:1");
        order.verify(store).restoreSeats(2, 1, "member:1");
        order.verify(store).takeSeats(2, 1, "member:1");
        order.verify(store).createHold(org.mockito.ArgumentMatchers.eq(1L), org.mockito.ArgumentMatchers.eq(2L),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(sessionHash),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("member:1"));
        order.verify(tokenStore).consume(anyString(), anyString(), anyString());
    }

    @Test
    @Tag("S-26-006/D-15001/17")
    void paymentInProgressPreventsChangingDepartureOrParty() {
        var store = mock(ReservationEntryStore.class);
        var sessions = mock(SessionStore.class);
        var locker = mock(RowLocker.class);
        var tokenStore = mock(ReceptionTokenStore.class);
        var tx = new FakeTransactionBoundary();
        var service = new StartReservationHold(store, sessions, tx, locker, new ReceptionTokens(tokenStore, tx),
            new ReservationParameters(10, 21, 7, 15, 14, 12, 3, 9), new BankCalendar(date -> false),
            Clock.fixed(NOW, ZoneId.of("Asia/Tokyo")), appLogger());
        var sessionHash = SessionIds.hash(SESSION);
        var member = new ReservationEntryStore.Member(1, "山田", "太郎", "ヤマダ", "タロウ",
            LocalDate.of(1990, 1, 1), Gender.MALE, "09012345678", "a@example.com", true);
        when(locker.lock(org.mockito.ArgumentMatchers.any())).thenReturn(true);
        when(sessions.lockForRequest(sessionHash)).thenReturn(Optional.of(new SessionStore.LockedSession(
            sessionHash, 1L, SessionStatus.ACTIVE, NOW, NOW, NOW)));
        when(store.findActiveHold(1)).thenReturn(Optional.of(
            new ActiveHold(4, 2, 1, 0, sessionHash, NOW.plusSeconds(600), true)));
        when(store.findMember(1)).thenReturn(Optional.of(member));
        when(store.findDeparture(2)).thenReturn(Optional.of(new ReservationEntryStore.Departure(
            2, "旅行", TODAY.plusDays(30), 30000, 20000, 4, DepartureStatus.RECRUITING, TourType.OVERNIGHT)));
        when(store.findDeparture(3)).thenReturn(Optional.of(new ReservationEntryStore.Departure(
            3, "旅行", TODAY.plusDays(30), 30000, 20000, 4, DepartureStatus.RECRUITING, TourType.OVERNIGHT)));

        assertThat(service.start(SESSION, 1, 3, new ReservationParty(1, 0, 0), TOKEN, false))
            .isEqualTo(new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.PAYMENT_IN_PROGRESS, 3));
        assertThat(service.start(SESSION, 1, 3, new ReservationParty(1, 0, 0), TOKEN, true))
            .isEqualTo(new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.PAYMENT_IN_PROGRESS, 3));
        assertThat(service.start(SESSION, 1, 2, new ReservationParty(2, 0, 0), TOKEN, true))
            .isEqualTo(new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.PAYMENT_IN_PROGRESS, 2));
        verify(store, never()).releaseHold(4, "member:1");
        verify(store, never()).takeSeats(org.mockito.ArgumentMatchers.anyLong(),
            org.mockito.ArgumentMatchers.anyInt(), anyString());
        verify(tokenStore, never()).consume(anyString(), anyString(), anyString());
    }

    @Test
    @Tag("S-26-006/D-15001/17")
    void replacementRechecksPaymentInProgressAfterLockingHold() {
        var store = mock(ReservationEntryStore.class);
        var sessions = mock(SessionStore.class);
        var locker = mock(RowLocker.class);
        var tokenStore = mock(ReceptionTokenStore.class);
        var tx = new FakeTransactionBoundary();
        var service = new StartReservationHold(store, sessions, tx, locker, new ReceptionTokens(tokenStore, tx),
            new ReservationParameters(10, 21, 7, 15, 14, 12, 3, 9), new BankCalendar(date -> false),
            Clock.fixed(NOW, ZoneId.of("Asia/Tokyo")), appLogger());
        var sessionHash = SessionIds.hash(SESSION);
        var initialHold = new ActiveHold(4, 2, 1, 0, sessionHash, NOW.plusSeconds(600), false);
        var paymentHold = new ActiveHold(4, 2, 1, 0, sessionHash, NOW.plusSeconds(600), true);
        when(locker.lock(org.mockito.ArgumentMatchers.any())).thenReturn(true);
        when(sessions.lockForRequest(sessionHash)).thenReturn(Optional.of(new SessionStore.LockedSession(
            sessionHash, 1L, SessionStatus.ACTIVE, NOW, NOW, NOW)));
        when(store.findActiveHold(1)).thenReturn(Optional.of(initialHold), Optional.of(paymentHold));
        when(store.findMember(1)).thenReturn(Optional.of(new ReservationEntryStore.Member(
            1, "山田", "太郎", "ヤマダ", "タロウ", LocalDate.of(1990, 1, 1), Gender.MALE,
            "09012345678", "a@example.com", true)));
        when(store.findDeparture(2)).thenReturn(Optional.of(new ReservationEntryStore.Departure(
            2, "旅行", TODAY.plusDays(30), 30000, 20000, 4, DepartureStatus.RECRUITING, TourType.OVERNIGHT)));

        assertThat(service.start(SESSION, 1, 2, new ReservationParty(2, 0, 0), TOKEN, true))
            .isEqualTo(new ReservationEntryResult.Rejected(
                ReservationEntryResult.Reason.PAYMENT_IN_PROGRESS, 2));
        verify(locker).lock(new LockKey(LockTarget.HOLD, 4));
        verify(store, never()).releaseHold(4, "member:1");
        verify(store, never()).restoreSeats(2, 1, "member:1");
        verify(tokenStore, never()).consume(anyString(), anyString(), anyString());
    }

    private static AppLogger appLogger() {
        return new AppLogger((level, line) -> { }, Clock.fixed(NOW, ZoneId.of("UTC")));
    }
}
