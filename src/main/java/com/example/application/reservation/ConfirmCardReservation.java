package com.example.application.reservation;

import com.example.application.outbound.OutboundMailPayload;
import com.example.application.outbound.OutboundRequests;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.code.PaymentMethod;
import com.example.domain.code.PaymentOrderStatus;
import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockSession;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import com.example.domain.outbound.NewOutboundRequest;
import com.example.domain.payment.CardPaymentOrderRules;
import com.example.domain.payment.CardPaymentOutcome;
import com.example.domain.reservation.CardPaymentGateway;
import com.example.domain.reservation.CardPaymentOrderStore;
import com.example.domain.reservation.CardReservationEligibility;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationNumbers;
import com.example.domain.reservation.ReservationParticipants;
import java.time.Clock;
import java.util.List;

public final class ConfirmCardReservation {
    private static final String ACTOR_PREFIX = "member:";

    private final ReservationEntryStore store;
    private final CardPaymentOrderStore paymentOrders;
    private final CardPaymentGateway paymentGateway;
    private final CardReservationSnapshotCodec snapshotCodec;
    private final PrepareCardReservation prepareCardReservation;
    private final OutboundRequests outbound;
    private final TransactionBoundary tx;
    private final RowLocker locker;
    private final Clock clock;

    public ConfirmCardReservation(ReservationEntryStore store, CardPaymentOrderStore paymentOrders,
                                  CardPaymentGateway paymentGateway, CardReservationSnapshotCodec snapshotCodec,
                                  PrepareCardReservation prepareCardReservation, OutboundRequests outbound,
                                  TransactionBoundary tx, RowLocker locker, Clock clock) {
        this.store = store;
        this.paymentOrders = paymentOrders;
        this.paymentGateway = paymentGateway;
        this.snapshotCodec = snapshotCodec;
        this.prepareCardReservation = prepareCardReservation;
        this.outbound = outbound;
        this.tx = tx;
        this.locker = locker;
        this.clock = clock;
    }

    public ReservationConfirmationResult confirm(String sessionId, long memberId, ReservationBooking booking,
                                                   String paymentToken, String receiptToken) {
        PrepareCardReservation.Prepared prepared =
            prepareCardReservation.prepare(sessionId, memberId, booking, paymentToken, receiptToken);
        if (prepared.order() == null) {
            return prepared.result();
        }
        return handleCardResult(prepared.order().paymentOrderNo(), chargeAndInquire(prepared.order(), paymentToken));
    }

    public ReservationConfirmationResult inquireAndHandle(String paymentOrderNo) {
        return handleCardResult(paymentOrderNo, inquire(paymentOrderNo));
    }

    public ReservationConfirmationResult cancelUnreservedCardPayment(CardPaymentOrderStore.Order order) {
        CardPaymentGateway.Result result;
        try {
            tx.requireNoTransaction();
            result = paymentGateway.cancel(order.paymentOrderNo(), order.cardPaymentNo(), order.amount());
        } catch (RuntimeException e) {
            result = new CardPaymentGateway.Result(CardPaymentGateway.Status.UNKNOWN, null, null);
        }
        if (result != null && result.status() == CardPaymentGateway.Status.CANCELLED) {
            return completeCardCancellation(order.paymentOrderNo());
        }
        return new ReservationConfirmationResult.CardPending(order.paymentOrderNo());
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
            result = inquire(order.paymentOrderNo());
        }
        return result;
    }

    private CardPaymentGateway.Result inquire(String paymentOrderNo) {
        try {
            tx.requireNoTransaction();
            CardPaymentGateway.Result result = paymentGateway.inquire(paymentOrderNo);
            return result == null
                ? new CardPaymentGateway.Result(CardPaymentGateway.Status.UNKNOWN, null, null) : result;
        } catch (RuntimeException e) {
            return new CardPaymentGateway.Result(CardPaymentGateway.Status.UNKNOWN, null, null);
        }
    }

    private ReservationConfirmationResult handleCardResult(String paymentOrderNo, CardPaymentGateway.Result result) {
        CardPaymentOutcome outcome = CardPaymentOutcome.from(result);
        if (outcome == CardPaymentOutcome.UNKNOWN) {
            markCardUnknown(paymentOrderNo);
            return new ReservationConfirmationResult.CardPending(paymentOrderNo);
        }
        return switch (outcome) {
            case SUCCEEDED -> finalizeCardSuccess(paymentOrderNo, result.cardPaymentNo());
            case FAILED -> failCardPayment(paymentOrderNo);
            case CANCELLED -> completeCardCancellation(paymentOrderNo);
            case UNKNOWN -> new ReservationConfirmationResult.CardPending(paymentOrderNo);
        };
    }

    private ReservationConfirmationResult finalizeCardSuccess(String paymentOrderNo, String cardPaymentNo) {
        CardFinalization finalization = tx.required(() -> {
            CardPaymentOrderStore.Order order = lockCardOrder(paymentOrderNo);
            if (order == null) {
                return CardFinalization.rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
            }
            if (order.reservationId() != null && order.reservationNo() != null) {
                return CardFinalization.completed(order.reservationNo());
            }
            CardReservationSnapshot snapshot = snapshotCodec.decode(order.reservationInput());
            ReservationBooking booking = snapshot.booking();
            ReservationEntryStore.ActiveHold hold = order.reservationHoldId() == null ? null
                : store.findActiveHoldById(order.reservationHoldId()).orElse(null);
            var member = store.findMember(snapshot.memberId()).orElse(null);
            var departure = store.findDeparture(booking.departureId()).orElse(null);
            boolean canComplete = CardReservationEligibility.canComplete(order.status(), hold, member, departure,
                booking.party(), participants(booking), order.amount());
            if (!canComplete) {
                paymentOrders.updateResult(paymentOrderNo, PaymentOrderStatus.SUCCEEDED, cardPaymentNo, null,
                    clock.instant(), ACTOR_PREFIX + snapshot.memberId());
                return CardFinalization.cancel(withCardPaymentNo(order, cardPaymentNo));
            }
            String actor = ACTOR_PREFIX + snapshot.memberId();
            ReservationEntryStore.Reservation reservation = null;
            for (int attempt = 0; attempt < 5 && reservation == null; attempt++) {
                reservation = store.createReservation(ReservationNumbers.generate(), snapshot.memberId(),
                    departure.departureId(), booking.party(), order.amount(), booking.contact(), PaymentMethod.CARD,
                    null, actor).orElse(null);
            }
            if (reservation == null) {
                paymentOrders.updateResult(paymentOrderNo, PaymentOrderStatus.SUCCEEDED, cardPaymentNo, null,
                    clock.instant(), actor);
                return CardFinalization.cancel(withCardPaymentNo(order, cardPaymentNo));
            }
            store.createParticipants(reservation.reservationId(), participants(booking), actor);
            store.createPaidCardPayment(reservation.reservationId(), order.amount(), paymentOrderNo, cardPaymentNo,
                clock.instant(), actor);
            if (!paymentOrders.updateResult(paymentOrderNo, PaymentOrderStatus.SUCCEEDED, cardPaymentNo,
                    reservation.reservationId(), clock.instant(), actor)
                || !store.convertPaymentHold(hold.reservationHoldId(), actor)) {
                throw new IllegalStateException("カード決済・予約・仮押さえを一括確定できませんでした");
            }
            var representative = booking.participants().stream()
                .min(java.util.Comparator.comparingInt(ReservationBooking.Participant::order))
                .orElseThrow(() -> new IllegalStateException("予約代表者が見つかりません"));
            outbound.record(NewOutboundRequest.mail("reservation-confirmed:" + reservation.reservationId(),
                OutboundMailPayload.json("template", "M-00003", "reservationId", reservation.reservationId(),
                    "to", booking.contact().email(), "representativeName",
                    representative.lastName() + representative.firstName(), "reservationNo",
                    reservation.reservationNo(), "tourName", departure.tourName(), "departureDate",
                    departure.departureDate().toString(), "participantCount", booking.party().totalParticipants(),
                    "totalPrice", order.amount(), "accountNumber", null, "paymentDueDate", null)), actor);
            return CardFinalization.completed(reservation.reservationNo());
        });
        if (finalization.reservationNo() != null) {
            return new ReservationConfirmationResult.Completed(finalization.reservationNo());
        }
        if (finalization.order() == null) {
            return rejected(finalization.reason());
        }
        return cancelUnreservedCardPayment(finalization.order());
    }

    private ReservationConfirmationResult completeCardCancellation(String paymentOrderNo) {
        return tx.required(() -> {
            CardPaymentOrderStore.Order order = lockCardOrder(paymentOrderNo);
            if (order == null) {
                return rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
            }
            if (order.reservationId() != null) {
                return order.reservationNo() == null ? rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE)
                    : new ReservationConfirmationResult.Completed(order.reservationNo());
            }
            if (order.reservationHoldId() != null) {
                var hold = store.findActiveHoldById(order.reservationHoldId()).orElse(null);
                if (hold != null && hold.inPayment()) {
                    int seats = hold.adultSeats() + hold.childSeats();
                    String actor = ACTOR_PREFIX + snapshotCodec.decode(order.reservationInput()).memberId();
                    if (!store.setHoldInPayment(hold.reservationHoldId(), false, actor)
                        || !store.releaseHoldAndRestoreSeats(hold.reservationHoldId(), hold.departureId(), seats,
                            actor)) {
                        throw new IllegalStateException("取消済み決済の仮押さえを解放できませんでした");
                    }
                }
            }
            paymentOrders.updateResult(paymentOrderNo, PaymentOrderStatus.CANCELLED, order.cardPaymentNo(), null,
                clock.instant(), "payment");
            return new ReservationConfirmationResult.CardCancelled();
        });
    }

    private ReservationConfirmationResult failCardPayment(String paymentOrderNo) {
        return tx.required(() -> {
            CardPaymentOrderStore.Order order = lockCardOrder(paymentOrderNo);
            if (order == null) {
                return rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
            }
            if (order.reservationId() != null && order.reservationNo() != null) {
                return new ReservationConfirmationResult.Completed(order.reservationNo());
            }
            if (order.reservationHoldId() != null) {
                var hold = store.findActiveHoldById(order.reservationHoldId()).orElse(null);
                if (hold != null && hold.inPayment()) {
                    store.setHoldInPayment(hold.reservationHoldId(), false,
                        ACTOR_PREFIX + snapshotCodec.decode(order.reservationInput()).memberId());
                }
            }
            paymentOrders.updateResult(paymentOrderNo, PaymentOrderStatus.FAILED, null, null, null, "payment");
            return new ReservationConfirmationResult.CardFailed(paymentOrderNo);
        });
    }

    private void markCardUnknown(String paymentOrderNo) {
        tx.required(() -> {
            CardPaymentOrderStore.Order order = lockCardOrder(paymentOrderNo);
            if (order != null && CardPaymentOrderRules.canMarkUnknown(order.status(), order.reservationId())) {
                paymentOrders.updateResult(paymentOrderNo, PaymentOrderStatus.UNKNOWN, order.cardPaymentNo(), null,
                    null, "payment");
            }
            return null;
        });
    }

    private CardPaymentOrderStore.Order lockCardOrder(String paymentOrderNo) {
        CardPaymentOrderStore.Order initial = paymentOrders.find(paymentOrderNo).orElse(null);
        if (initial == null) {
            return null;
        }
        CardReservationSnapshot snapshot = snapshotCodec.decode(initial.reservationInput());
        LockSession locks = new LockSession(locker);
        if (store.findMember(snapshot.memberId()).isPresent()) {
            locks.lock(new LockKey(LockTarget.MEMBER, snapshot.memberId()));
        }
        locks.lock(new LockKey(LockTarget.DEPARTURE, snapshot.booking().departureId()));
        if (initial.reservationHoldId() != null) {
            locks.lock(new LockKey(LockTarget.HOLD, initial.reservationHoldId()));
        }
        if (!locks.lock(new LockKey(LockTarget.PAYMENT_ORDER, paymentOrderNo))) {
            return null;
        }
        return paymentOrders.find(paymentOrderNo).orElse(null);
    }

    private static CardPaymentOrderStore.Order withCardPaymentNo(CardPaymentOrderStore.Order order,
                                                                  String cardPaymentNo) {
        return new CardPaymentOrderStore.Order(order.paymentOrderNo(), order.operationKey(),
            order.reservationHoldId(), order.reservationId(), order.amount(), PaymentOrderStatus.SUCCEEDED,
            cardPaymentNo, order.reservationInput(), order.reservationNo());
    }

    private static List<ReservationEntryStore.Participant> participants(ReservationBooking booking) {
        return booking.participants().stream()
            .map(p -> new ReservationEntryStore.Participant(p.order(), p.type(), p.lastName(), p.firstName(),
                p.lastNameKana(), p.firstNameKana(), p.gender(), p.birthDate()))
            .toList();
    }

    private static ReservationConfirmationResult rejected(ReservationConfirmationResult.Reason reason) {
        return new ReservationConfirmationResult.Rejected(reason);
    }

    private record CardFinalization(String reservationNo, CardPaymentOrderStore.Order order,
                                    ReservationConfirmationResult.Reason reason) {
        private static CardFinalization completed(String reservationNo) {
            return new CardFinalization(reservationNo, null, null);
        }

        private static CardFinalization cancel(CardPaymentOrderStore.Order order) {
            return new CardFinalization(null, order, null);
        }

        private static CardFinalization rejected(ReservationConfirmationResult.Reason reason) {
            return new CardFinalization(null, null, reason);
        }
    }
}
