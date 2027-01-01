package com.example.application.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.application.FakeTransactionBoundary;
import com.example.application.session.ReceptionTokens;
import com.example.domain.code.DepartureStatus;
import com.example.domain.code.Gender;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.SessionStatus;
import com.example.domain.code.TourType;
import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import com.example.domain.reservation.CardPaymentOrderStore;
import com.example.domain.reservation.ReservationContact;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.security.ReceptionTokenStore;
import com.example.domain.session.SessionIds;
import com.example.domain.session.SessionStore;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

@Tag("REQ-22006")
class PrepareCardReservationTest {
    private static final String SESSION = "session";
    private static final String TOKEN = "x".repeat(43);
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    @Test
    @Tag("S-26-006/D-15001/20")
    void expiredBookingReleasesHoldBeforeCreatingPaymentOrder() {
        var store = mock(ReservationEntryStore.class);
        var paymentOrders = mock(CardPaymentOrderStore.class);
        var snapshotCodec = mock(CardReservationSnapshotCodec.class);
        var sessions = mock(SessionStore.class);
        var locker = mock(RowLocker.class);
        var tokenStore = mock(ReceptionTokenStore.class);
        var tx = new FakeTransactionBoundary();
        var service = new PrepareCardReservation(store, paymentOrders, snapshotCodec, sessions, locker,
            new ReceptionTokens(tokenStore, tx),
            new ReservationParameters(10, 21, 7, 15, 14, 12, 3, 9),
            Clock.fixed(NOW, ZoneId.of("Asia/Tokyo")));
        String hash = SessionIds.hash(SESSION);
        var hold = new ReservationEntryStore.ActiveHold(3, 2, 1, 0, hash, NOW.plusSeconds(600), false);
        when(locker.lock(any())).thenReturn(true);
        when(tokenStore.consume(anyString(), anyString(), anyString())).thenReturn(true);
        when(tokenStore.findQuote(anyString(), anyString(), anyString())).thenReturn(Optional.of(quote()));
        when(sessions.lockForRequest(hash)).thenReturn(Optional.of(new SessionStore.LockedSession(
            hash, 1L, SessionStatus.ACTIVE, NOW, NOW, NOW)));
        when(store.findActiveHold(1)).thenReturn(Optional.of(hold));
        when(store.findMember(1)).thenReturn(Optional.of(new ReservationEntryStore.Member(
            1, "山田", "太郎", "ヤマダ", "タロウ", LocalDate.of(1990, 1, 1), Gender.MALE,
            "09012345678", "a@example.com", true)));
        when(store.findDeparture(2)).thenReturn(Optional.of(new ReservationEntryStore.Departure(
            2, "旅行", TODAY.plusDays(9), 30000, 20000, 4, DepartureStatus.RECRUITING, TourType.OVERNIGHT)));
        when(store.releaseHoldAndRestoreSeats(3, 2, 1, "member:1")).thenReturn(true);
        var booking = new ReservationBooking(3, 2, new ReservationParty(1, 0, 0),
            ReservationContact.parse("09012345678", "a@example.com").orElseThrow(), TODAY,
            List.of(new ReservationBooking.Participant(1, ParticipantType.ADULT, "山田", "太郎", "ヤマダ",
                "タロウ", Gender.MALE, LocalDate.of(1990, 1, 1))));

        assertThat(service.prepare(SESSION, 1, booking, "gateway-token", TOKEN).result())
            .isEqualTo(new ReservationConfirmationResult.Rejected(
                ReservationConfirmationResult.Reason.BOOKING_CLOSED));
        verify(store).releaseHoldAndRestoreSeats(3, 2, 1, "member:1");
        verify(paymentOrders, never()).create(any(), anyString());
    }

    @Test
    @Tag("S-26-006/D-15001/20")
    void bookingCutoffAtMidnightReleasesHoldBeforeCreatingPaymentOrder() {
        Instant holdCreatedAt = Instant.parse("2026-11-30T14:58:00Z");
        Instant confirmationAt = Instant.parse("2026-11-30T15:00:00Z");
        var clock = Clock.fixed(confirmationAt, ZoneId.of("Asia/Tokyo"));
        var store = mock(ReservationEntryStore.class);
        var paymentOrders = mock(CardPaymentOrderStore.class);
        var snapshotCodec = mock(CardReservationSnapshotCodec.class);
        var sessions = mock(SessionStore.class);
        var locker = mock(RowLocker.class);
        var tokenStore = mock(ReceptionTokenStore.class);
        var tx = new FakeTransactionBoundary();
        var parameters = new ReservationParameters(10, 21, 7, 15, 14, 12, 3, 9);
        var service = new PrepareCardReservation(store, paymentOrders, snapshotCodec, sessions, locker,
            new ReceptionTokens(tokenStore, tx), parameters, clock);
        String hash = SessionIds.hash(SESSION);
        LocalDate departureDate = LocalDate.of(2026, 12, 10);
        var hold = new ReservationEntryStore.ActiveHold(
            3, 2, 1, 0, hash, holdCreatedAt.plusSeconds(600), false);
        when(locker.lock(any())).thenReturn(true);
        when(tokenStore.consume(anyString(), anyString(), anyString())).thenReturn(true);
        when(tokenStore.findQuote(anyString(), anyString(), anyString())).thenReturn(Optional.of(quote()));
        when(sessions.lockForRequest(hash)).thenReturn(Optional.of(new SessionStore.LockedSession(
            hash, 1L, SessionStatus.ACTIVE, confirmationAt, confirmationAt, confirmationAt)));
        when(store.findActiveHold(1)).thenReturn(Optional.of(hold));
        when(store.findMember(1)).thenReturn(Optional.of(new ReservationEntryStore.Member(
            1, "山田", "太郎", "ヤマダ", "タロウ", LocalDate.of(1990, 1, 1), Gender.MALE,
            "09012345678", "a@example.com", true)));
        when(store.findDeparture(2)).thenReturn(Optional.of(new ReservationEntryStore.Departure(
            2, "旅行", departureDate, 30000, 20000, 4, DepartureStatus.RECRUITING, TourType.OVERNIGHT)));
        when(store.releaseHoldAndRestoreSeats(3, 2, 1, "member:1")).thenReturn(true);
        var booking = new ReservationBooking(3, 2, new ReservationParty(1, 0, 0),
            ReservationContact.parse("09012345678", "a@example.com").orElseThrow(), LocalDate.of(2026, 11, 30),
            List.of(new ReservationBooking.Participant(1, ParticipantType.ADULT, "山田", "太郎", "ヤマダ",
                "タロウ", Gender.MALE, LocalDate.of(1990, 1, 1))));

        assertThat(parameters.bookingCutoff(departureDate)).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(service.prepare(SESSION, 1, booking, "gateway-token", TOKEN).result())
            .isEqualTo(new ReservationConfirmationResult.Rejected(
                ReservationConfirmationResult.Reason.BOOKING_CLOSED));
        verify(store).releaseHoldAndRestoreSeats(3, 2, 1, "member:1");
        verify(paymentOrders, never()).create(any(), anyString());
    }

    @Test
    @Tag("S-11-001/D-06007/7")
    void locksInCommonOrderAndConsumesReceiptAfterSavingPaymentOrder() {
        var store = mock(ReservationEntryStore.class);
        var paymentOrders = mock(CardPaymentOrderStore.class);
        var snapshotCodec = mock(CardReservationSnapshotCodec.class);
        var sessions = mock(SessionStore.class);
        var locker = mock(RowLocker.class);
        var tokenStore = mock(ReceptionTokenStore.class);
        var tx = new FakeTransactionBoundary();
        var tokens = new ReceptionTokens(tokenStore, tx);
        var clock = Clock.fixed(NOW, ZoneId.of("Asia/Tokyo"));
        var service = new PrepareCardReservation(store, paymentOrders, snapshotCodec, sessions, locker, tokens,
            new ReservationParameters(10, 21, 7, 15, 14, 12, 3, 9), clock);
        var sessionHash = SessionIds.hash(SESSION);
        var hold = new ReservationEntryStore.ActiveHold(3, 2, 1, 0, sessionHash, NOW.plusSeconds(600), false);
        var member = new ReservationEntryStore.Member(1, "山田", "太郎", "ヤマダ", "タロウ",
            LocalDate.of(1990, 1, 1), Gender.MALE, "09012345678", "a@example.com", true);
        var departure = new ReservationEntryStore.Departure(2, "旅行", TODAY.plusDays(30), 30000, 20000,
            4, DepartureStatus.RECRUITING, TourType.OVERNIGHT);
        var booking = new ReservationBooking(3, 2, new ReservationParty(1, 0, 0),
            ReservationContact.parse("09012345678", "a@example.com").orElseThrow(), TODAY.plusDays(7),
            List.of(new ReservationBooking.Participant(1, ParticipantType.ADULT,
                "山田", "太郎", "ヤマダ", "タロウ", Gender.MALE, LocalDate.of(1990, 1, 1))));
        when(locker.lock(any())).thenReturn(true);
        when(tokenStore.consume(anyString(), anyString(), anyString())).thenReturn(true);
        when(tokenStore.findQuote(anyString(), anyString(), anyString())).thenReturn(Optional.of(quote()));
        when(sessions.lockForRequest(sessionHash)).thenReturn(Optional.of(new SessionStore.LockedSession(
            sessionHash, 1L, SessionStatus.ACTIVE, NOW, NOW, NOW)));
        when(store.findActiveHold(1)).thenReturn(Optional.of(hold));
        when(store.findMember(1)).thenReturn(Optional.of(member));
        when(store.findDeparture(2)).thenReturn(Optional.of(departure));
        when(store.setHoldInPayment(3, true, "member:1")).thenReturn(true);
        when(snapshotCodec.encode(any())).thenReturn("{}");
        when(paymentOrders.create(any(), anyString())).thenReturn(true);

        PrepareCardReservation.Prepared prepared = service.prepare(SESSION, 1, booking, "gateway-token", TOKEN);

        assertThat(prepared.order()).isNotNull();
        assertThat(prepared.result()).isNull();
        InOrder order = inOrder(locker, sessions, store, paymentOrders, tokenStore);
        order.verify(locker).lock(new LockKey(LockTarget.MEMBER, 1));
        order.verify(locker).lock(new LockKey(LockTarget.DEPARTURE, 2));
        order.verify(locker).lock(new LockKey(LockTarget.SESSION, sessionHash));
        order.verify(sessions).lockForRequest(sessionHash);
        order.verify(locker).lock(new LockKey(LockTarget.HOLD, 3));
        order.verify(store).setHoldInPayment(3, true, "member:1");
        order.verify(paymentOrders).create(any(), anyString());
        order.verify(tokenStore).consume(anyString(), anyString(), anyString());
    }

    private static com.example.domain.reservation.ReservationQuote quote() {
        return com.example.domain.reservation.ReservationQuote.calculate(3, 2, new ReservationParty(1, 0, 0),
            30000, 20000, new java.math.BigDecimal("0.10"));
    }
}
