package com.example.application.reservation;

import com.example.application.session.ReceptionTokens;
import com.example.application.outbound.OutboundMailPayload;
import com.example.application.outbound.OutboundRequests;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.code.DepartureStatus;
import com.example.domain.code.PaymentOrderStatus;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.PaymentMethod;
import com.example.domain.code.SessionStatus;
import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockSession;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import com.example.domain.message.MessageId;
import com.example.domain.outbound.NewOutboundRequest;
import com.example.domain.payment.CardPaymentOutcome;
import com.example.domain.payment.CardPaymentOrderRules;
import com.example.domain.reservation.CardReservationEligibility;
import com.example.domain.reservation.ReservationConfirmationTerms;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationHold;
import com.example.domain.reservation.ReservationNumbers;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.ReservationParticipants;
import com.example.domain.reservation.ReservationPrice;
import com.example.domain.reservation.CardPaymentGateway;
import com.example.domain.reservation.CardPaymentOrderStore;
import com.example.domain.session.SessionIds;
import com.example.domain.session.SessionPolicy;
import com.example.domain.session.SessionStore;
import com.example.domain.time.BankCalendar;
import com.example.domain.time.BusinessTime;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** SC-02からの仮押さえ作成と予約入力情報の組み立て。 */
public final class ReservationEntry {

    private static final String ACTOR_PREFIX = "member:";

    private final ReservationEntryStore store;
    private final CardPaymentOrderStore paymentOrders;
    private final CardPaymentGateway paymentGateway;
    private final CardReservationSnapshotCodec snapshotCodec;
    private final PrepareCardReservation prepareCardReservation;
    private final SessionStore sessions;
    private final OutboundRequests outbound;
    private final TransactionBoundary tx;
    private final RowLocker locker;
    private final ReceptionTokens receptionTokens;
    private final ReservationParameters parameters;
    private final BankCalendar bankCalendar;
    private final Clock clock;

    public ReservationEntry(ReservationEntryStore store, CardPaymentOrderStore paymentOrders,
                            CardPaymentGateway paymentGateway, CardReservationSnapshotCodec snapshotCodec,
                            PrepareCardReservation prepareCardReservation, SessionStore sessions,
                            OutboundRequests outbound,
                            TransactionBoundary tx,
                            RowLocker locker, ReceptionTokens receptionTokens, ReservationParameters parameters,
                            BankCalendar bankCalendar, Clock clock) {
        this.store = store;
        this.paymentOrders = paymentOrders;
        this.paymentGateway = paymentGateway;
        this.snapshotCodec = snapshotCodec;
        this.prepareCardReservation = prepareCardReservation;
        this.sessions = sessions;
        this.outbound = outbound;
        this.tx = tx;
        this.locker = locker;
        this.receptionTokens = receptionTokens;
        this.parameters = parameters;
        this.bankCalendar = bankCalendar;
        this.clock = clock;
    }

    public ReservationConfirmationResult confirmCard(String sessionId, long memberId, ReservationBooking booking,
                                                       String paymentToken, String receiptToken) {
        if (sessionId == null || memberId < 1 || booking == null || paymentToken == null
            || paymentToken.isBlank() || paymentToken.length() > 4096) {
            return rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST);
        }
        PrepareCardReservation.Prepared prepared =
            prepareCardReservation.prepare(sessionId, memberId, booking, paymentToken, receiptToken);
        if (prepared.order() == null) {
            return prepared.result();
        }
        CardPaymentGateway.Result result = chargeAndInquire(prepared.order(), paymentToken);
        return handleCardResult(prepared.order().paymentOrderNo(), result);
    }

    public ReservationConfirmationResult checkCardPayment(String sessionId, long memberId, String paymentOrderNo) {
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
            case CANCEL_UNRESERVED -> cancelUnreservedCardPayment(order);
            case INQUIRE -> handleCardResult(paymentOrderNo, inquire(paymentOrderNo));
        };
    }

    public boolean cardPaymentBelongsTo(long memberId, String paymentOrderNo) {
        if (memberId < 1 || paymentOrderNo == null || paymentOrderNo.isBlank()) {
            return false;
        }
        return paymentOrders.find(paymentOrderNo)
            .map(order -> snapshotCodec.decode(order.reservationInput()).memberId() == memberId)
            .orElse(false);
    }

    public ReservationEntryStore.Completion completion(String reservationNo) {
        return store.findCompletion(reservationNo).orElse(null);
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
            List<ReservationEntryStore.Participant> participants = booking.participants().stream()
                .map(p -> new ReservationEntryStore.Participant(p.order(), p.type(), p.lastName(), p.firstName(),
                    p.lastNameKana(), p.firstNameKana(), p.gender(), p.birthDate()))
                .toList();
            store.createParticipants(reservation.reservationId(), participants, actor);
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

    private ReservationConfirmationResult cancelUnreservedCardPayment(CardPaymentOrderStore.Order order) {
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
                    if (!store.setHoldInPayment(hold.reservationHoldId(), false,
                            ACTOR_PREFIX + snapshotCodec.decode(order.reservationInput()).memberId())
                        || !store.releaseHoldAndRestoreSeats(hold.reservationHoldId(), hold.departureId(), seats,
                            ACTOR_PREFIX + snapshotCodec.decode(order.reservationInput()).memberId())) {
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
