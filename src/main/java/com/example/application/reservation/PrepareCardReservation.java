package com.example.application.reservation;

import com.example.application.session.ReceptionTokens;
import com.example.domain.code.DepartureStatus;
import com.example.domain.code.PaymentOrderStatus;
import com.example.domain.code.SessionStatus;
import com.example.domain.lock.RowLocker;
import com.example.domain.payment.CardPaymentOrderRules;
import com.example.domain.reservation.CardPaymentOrderStore;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationHold;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.ReservationParticipants;
import com.example.domain.reservation.ReservationQuote;
import com.example.domain.session.SessionIds;
import com.example.domain.session.SessionPolicy;
import com.example.domain.session.SessionStore;
import com.example.domain.time.BusinessTime;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class PrepareCardReservation {
    private static final String ACTOR_PREFIX = "member:";

    private final ReservationEntryStore store;
    private final CardPaymentOrderStore paymentOrders;
    private final CardReservationSnapshotCodec snapshotCodec;
    private final SessionStore sessions;
    private final RowLocker locker;
    private final ReceptionTokens receptionTokens;
    private final ReservationParameters parameters;
    private final Clock clock;

    public PrepareCardReservation(ReservationEntryStore store, CardPaymentOrderStore paymentOrders,
                                  CardReservationSnapshotCodec snapshotCodec, SessionStore sessions,
                                  RowLocker locker, ReceptionTokens receptionTokens,
                                  ReservationParameters parameters, Clock clock) {
        this.store = store;
        this.paymentOrders = paymentOrders;
        this.snapshotCodec = snapshotCodec;
        this.sessions = sessions;
        this.locker = locker;
        this.receptionTokens = receptionTokens;
        this.parameters = parameters;
        this.clock = clock;
    }

    public Prepared prepare(String sessionId, long memberId, ReservationBooking booking, String paymentToken,
                            String receiptToken) {
        if (sessionId == null || memberId < 1 || booking == null || paymentToken == null
            || paymentToken.isBlank() || paymentToken.length() > 4096) {
            return Prepared.result(rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST));
        }
        var preparation = receptionTokens.executeQuoted(sessionId, ReservationActions.CARD, receiptToken,
            quote -> prepareInTransaction(sessionId, memberId, booking, quote));
        return preparation.orElseGet(() ->
            Prepared.result(rejected(ReservationConfirmationResult.Reason.REQUEST_ALREADY_USED)));
    }

    private Prepared prepareInTransaction(String sessionId, long memberId, ReservationBooking booking,
                                          ReservationQuote quote) {
        if (quote.holdId() != booking.reservationHoldId() || quote.departureId() != booking.departureId()
            || !quote.party().equals(booking.party())) {
            return Prepared.rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST);
        }
        String actor = ACTOR_PREFIX + memberId;
        var initialHold = store.findActiveHold(memberId).orElse(null);
        if (initialHold == null || initialHold.reservationHoldId() != booking.reservationHoldId()
            || initialHold.departureId() != booking.departureId()) {
            return Prepared.rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        String sessionHash = SessionIds.hash(sessionId);
        ReservationLocks locks = new ReservationLocks(locker);
        if (locks.request(memberId, initialHold.departureId(), sessionHash) != null) {
            return Prepared.rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED);
        }
        SessionStore.LockedSession session = sessions.lockForRequest(sessionHash).orElse(null);
        if (!activeMemberSession(session, memberId)) {
            return Prepared.rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED);
        }
        var expiredReason = SessionPolicy.expiredReason(session.lastActivityAt(), session.createdAt(), session.dbNow());
        if (expiredReason != null) {
            sessions.end(sessionHash, expiredReason, "visitor");
            return Prepared.rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED);
        }
        if (!locks.hold(initialHold.reservationHoldId())) {
            return Prepared.rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        var hold = store.findActiveHold(memberId).orElse(null);
        if (hold == null || hold.reservationHoldId() != initialHold.reservationHoldId()
            || !ReservationHold.from(hold.inPayment()).canStartPayment()
            || hold.adultSeats() != booking.party().adults()
            || hold.childSeats() != booking.party().children() || !sameSession(sessionHash, hold.sessionHash())) {
            return Prepared.rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        var member = store.findMember(memberId).orElse(null);
        if (member == null || !member.active()) {
            return Prepared.rejected(ReservationConfirmationResult.Reason.MEMBER_UNAVAILABLE);
        }
        var departure = store.findDeparture(hold.departureId()).orElse(null);
        LocalDate today = BusinessTime.today(clock);
        if (departure == null) {
            return Prepared.rejected(ReservationConfirmationResult.Reason.DEPARTURE_UNAVAILABLE);
        }
        if (today.isAfter(parameters.bookingCutoff(departure.departureDate()))) {
            int seats = hold.adultSeats() + hold.childSeats();
            if (!store.releaseHoldAndRestoreSeats(hold.reservationHoldId(), hold.departureId(), seats, actor)) {
                throw new IllegalStateException("仮押さえの解放と残席の復元を一括実行できませんでした");
            }
            return Prepared.rejected(ReservationConfirmationResult.Reason.BOOKING_CLOSED);
        }
        if (departure.status() == DepartureStatus.DEPARTURE_CANCELLED) {
            return Prepared.rejected(ReservationConfirmationResult.Reason.DEPARTURE_UNAVAILABLE);
        }
        if (!bookingMatchesMemberAndDeparture(booking, member, departure)) {
            return Prepared.rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST);
        }
        CardPaymentOrderStore.Order previous = paymentOrders.latestForHold(hold.reservationHoldId()).orElse(null);
        String operationKey = previous == null ? UUID.randomUUID().toString() : previous.operationKey();
        if (previous != null) {
            if (CardPaymentOrderRules.awaitsResult(previous.status())) {
                return Prepared.result(new ReservationConfirmationResult.CardPending(previous.paymentOrderNo()));
            }
            if (!locks.paymentOrder(previous.paymentOrderNo())) {
                return Prepared.rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
            }
            previous = paymentOrders.find(previous.paymentOrderNo()).orElse(null);
            if (previous == null || !CardPaymentOrderRules.retryableStatus(previous.status())
                || !CardPaymentOrderRules.canRetry(previous.status(), paymentOrders.countByOperationKey(operationKey))) {
                return Prepared.rejected(ReservationConfirmationResult.Reason.REQUEST_ALREADY_USED);
            }
        }
        if (!store.setHoldInPayment(hold.reservationHoldId(), true, actor)) {
            return Prepared.rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        String orderNo = UUID.randomUUID().toString();
        var order = new CardPaymentOrderStore.Order(orderNo, operationKey, hold.reservationHoldId(), null,
            quote.amounts().inclusive(), PaymentOrderStatus.PENDING, null,
            snapshotCodec.encode(new CardReservationSnapshot(memberId, booking, quote)), null);
        if (!paymentOrders.create(order, actor)) {
            throw new IllegalStateException("決済注文を保存できませんでした");
        }
        return Prepared.order(order);
    }

    private boolean bookingMatchesMemberAndDeparture(ReservationBooking booking,
                                                       ReservationEntryStore.Member member,
                                                       ReservationEntryStore.Departure departure) {
        List<ReservationEntryStore.Participant> participants = booking.participants().stream()
            .map(p -> new ReservationEntryStore.Participant(p.order(), p.type(), p.lastName(), p.firstName(),
                p.lastNameKana(), p.firstNameKana(), p.gender(), p.birthDate()))
            .toList();
        return ReservationParticipants.matches(booking.party(), participants, member, departure.departureDate(),
            parameters.adultMinAge(), parameters.childMinAge(), parameters.maxPartySize());
    }

    private static boolean activeMemberSession(SessionStore.LockedSession session, long memberId) {
        return session != null && session.status() == SessionStatus.ACTIVE
            && Long.valueOf(memberId).equals(session.memberId());
    }

    private static boolean sameSession(String expected, String actual) {
        return actual != null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
            actual.getBytes(StandardCharsets.US_ASCII));
    }

    private static ReservationConfirmationResult rejected(ReservationConfirmationResult.Reason reason) {
        return new ReservationConfirmationResult.Rejected(reason);
    }

    public record Prepared(CardPaymentOrderStore.Order order, ReservationConfirmationResult result) {
        private static Prepared order(CardPaymentOrderStore.Order order) {
            return new Prepared(order, null);
        }

        private static Prepared result(ReservationConfirmationResult result) {
            return new Prepared(null, result);
        }

        private static Prepared rejected(ReservationConfirmationResult.Reason reason) {
            return result(new ReservationConfirmationResult.Rejected(reason));
        }
    }
}
