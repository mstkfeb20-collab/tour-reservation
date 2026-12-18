package com.example.application.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.application.FakeTransactionBoundary;
import com.example.application.session.ReceptionTokens;
import com.example.domain.code.Gender;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.PaymentOrderStatus;
import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import com.example.domain.reservation.CardPaymentGateway;
import com.example.domain.reservation.CardPaymentOrderStore;
import com.example.domain.reservation.ReservationContact;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.security.ReceptionTokenStore;
import com.example.domain.session.SessionStore;
import com.example.domain.reservation.ReservationParameters;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

@Tag("REQ-22006")
class CheckCardReservationPaymentTest {
    @Test
    @Tag("S-26-006/D-15001/8")
    void locksMemberDepartureHoldAndPaymentOrderInCommonOrder() {
        var store = mock(ReservationEntryStore.class);
        var orders = mock(CardPaymentOrderStore.class);
        var gateway = mock(CardPaymentGateway.class);
        var codec = mock(CardReservationSnapshotCodec.class);
        var locker = mock(RowLocker.class);
        var tx = new FakeTransactionBoundary();
        var order = new CardPaymentOrderStore.Order("order-1", "operation-1", 3L, null, 30000,
            PaymentOrderStatus.PENDING, null, "snapshot", null);
        var booking = new ReservationBooking(3, 2, new ReservationParty(1, 0, 0),
            ReservationContact.parse("09012345678", "a@example.com").orElseThrow(), LocalDate.of(2026, 12, 8),
            List.of(new ReservationBooking.Participant(1, ParticipantType.ADULT, "山田", "太郎",
                "ヤマダ", "タロウ", Gender.MALE, LocalDate.of(1990, 1, 1))));
        var snapshot = new CardReservationSnapshot(1, booking);
        var member = new ReservationEntryStore.Member(1, "山田", "太郎", "ヤマダ", "タロウ",
            LocalDate.of(1990, 1, 1), Gender.MALE, "09012345678", "a@example.com", true);
        var prepare = new PrepareCardReservation(store, orders, codec, mock(SessionStore.class), locker,
            new ReceptionTokens(mock(ReceptionTokenStore.class), tx),
            new ReservationParameters(10, 21, 7, 15, 14), Clock.fixed(
                java.time.Instant.parse("2026-12-01T10:00:00Z"), ZoneId.of("Asia/Tokyo")));
        var confirm = new ConfirmCardReservation(store, orders, gateway, codec, prepare, null, tx, locker,
            Clock.systemUTC());
        var check = new CheckCardReservationPayment(orders, codec, confirm);
        when(orders.find("order-1")).thenReturn(Optional.of(order));
        when(codec.decode("snapshot")).thenReturn(snapshot);
        when(gateway.inquire("order-1"))
            .thenReturn(new CardPaymentGateway.Result(CardPaymentGateway.Status.FAILED, null, null));
        when(store.findMember(1)).thenReturn(Optional.of(member));
        when(locker.lock(any())).thenReturn(true);

        assertThat(check.check("session", 1, "order-1"))
            .isEqualTo(new ReservationConfirmationResult.CardFailed("order-1"));

        InOrder locks = inOrder(locker);
        locks.verify(locker).lock(new LockKey(LockTarget.MEMBER, 1));
        locks.verify(locker).lock(new LockKey(LockTarget.DEPARTURE, 2));
        locks.verify(locker).lock(new LockKey(LockTarget.HOLD, 3));
        locks.verify(locker).lock(new LockKey(LockTarget.PAYMENT_ORDER, "order-1"));
        org.mockito.Mockito.verify(orders).updateResult("order-1", PaymentOrderStatus.FAILED, null, null, null,
            "payment");
    }
}
