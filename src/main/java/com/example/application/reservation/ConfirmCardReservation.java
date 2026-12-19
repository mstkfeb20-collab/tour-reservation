package com.example.application.reservation;

import com.example.application.tx.TransactionBoundary;
import com.example.domain.reservation.CardPaymentGateway;
import com.example.domain.reservation.CardPaymentOrderStore;

public final class ConfirmCardReservation {
    private final PrepareCardReservation prepareCardReservation;
    private final CardPaymentGateway paymentGateway;
    private final TransactionBoundary tx;
    private final CardPaymentResultProcessor results;

    public ConfirmCardReservation(PrepareCardReservation prepareCardReservation, CardPaymentGateway paymentGateway,
                                  TransactionBoundary tx, CardPaymentResultProcessor results) {
        this.prepareCardReservation = prepareCardReservation;
        this.paymentGateway = paymentGateway;
        this.tx = tx;
        this.results = results;
    }

    public ReservationConfirmationResult confirm(String sessionId, long memberId, ReservationBooking booking,
                                                   String paymentToken, String receiptToken) {
        PrepareCardReservation.Prepared prepared =
            prepareCardReservation.prepare(sessionId, memberId, booking, paymentToken, receiptToken);
        if (prepared.order() == null) {
            return prepared.result();
        }
        return results.handleCardResult(prepared.order().paymentOrderNo(),
            chargeAndInquire(prepared.order(), paymentToken));
    }

    private CardPaymentGateway.Result chargeAndInquire(CardPaymentOrderStore.Order order, String paymentToken) {
        CardPaymentGateway.Result result;
        try {
            tx.requireNoTransaction();
            result = paymentGateway.charge(order.paymentOrderNo(), order.amount(), "JPY", paymentToken);
        } catch (RuntimeException e) {
            result = new CardPaymentGateway.Result(CardPaymentGateway.Status.UNKNOWN, null, null);
        }
        if (result == null) {
            result = new CardPaymentGateway.Result(CardPaymentGateway.Status.UNKNOWN, null, null);
        }
        for (int attempt = 0; result.status() == CardPaymentGateway.Status.UNKNOWN && attempt < 3; attempt++) {
            result = results.inquire(order.paymentOrderNo());
        }
        return result;
    }
}
