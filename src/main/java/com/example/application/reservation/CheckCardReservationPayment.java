package com.example.application.reservation;

import com.example.domain.payment.CardPaymentOrderRules;
import com.example.domain.reservation.CardPaymentOrderStore;

public final class CheckCardReservationPayment {
    private final CardPaymentOrderStore paymentOrders;
    private final CardReservationSnapshotCodec snapshotCodec;
    private final ConfirmCardReservation confirmCardReservation;

    public CheckCardReservationPayment(CardPaymentOrderStore paymentOrders,
                                       CardReservationSnapshotCodec snapshotCodec,
                                       ConfirmCardReservation confirmCardReservation) {
        this.paymentOrders = paymentOrders;
        this.snapshotCodec = snapshotCodec;
        this.confirmCardReservation = confirmCardReservation;
    }

    public ReservationConfirmationResult check(String sessionId, long memberId, String paymentOrderNo) {
        if (sessionId == null || memberId < 1 || paymentOrderNo == null || paymentOrderNo.isBlank()) {
            return rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST);
        }
        CardPaymentOrderStore.Order order = paymentOrders.find(paymentOrderNo).orElse(null);
        if (order == null) {
            return rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        CardReservationSnapshot snapshot = snapshotCodec.decode(order.reservationInput());
        if (snapshot.memberId() != memberId) {
            return rejected(ReservationConfirmationResult.Reason.MEMBER_UNAVAILABLE);
        }
        return switch (CardPaymentOrderRules.nextAction(order.status(), order.reservationId(), order.reservationNo())) {
            case COMPLETED -> new ReservationConfirmationResult.Completed(order.reservationNo());
            case CANCELLED -> new ReservationConfirmationResult.CardCancelled();
            case FAILED -> new ReservationConfirmationResult.CardFailed(paymentOrderNo);
            case CANCEL_UNRESERVED -> confirmCardReservation.cancelUnreservedCardPayment(order);
            case INQUIRE -> confirmCardReservation.inquireAndHandle(paymentOrderNo);
        };
    }

    public boolean belongsTo(long memberId, String paymentOrderNo) {
        if (memberId < 1 || paymentOrderNo == null || paymentOrderNo.isBlank()) {
            return false;
        }
        return paymentOrders.find(paymentOrderNo)
            .map(order -> snapshotCodec.decode(order.reservationInput()).memberId() == memberId)
            .orElse(false);
    }

    private static ReservationConfirmationResult rejected(ReservationConfirmationResult.Reason reason) {
        return new ReservationConfirmationResult.Rejected(reason);
    }
}
