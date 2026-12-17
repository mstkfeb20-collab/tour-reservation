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
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationNumbers;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.ReservationParty;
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

    public static final String START_ACTION = "RESERVATION_START";
    public static final String BOOK_ACTION = "RESERVATION_BOOK";
    public static final String CARD_ACTION = "RESERVATION_CARD";
    public static final String CANCEL_ACTION = "RESERVATION_CANCEL";
    private static final String ACTOR_PREFIX = "member:";
    private static final Duration IDLE_SESSION_LIFETIME = Duration.ofMinutes(30);
    private static final Duration ABSOLUTE_SESSION_LIFETIME = Duration.ofHours(12);

    private final ReservationEntryStore store;
    private final CardPaymentOrderStore paymentOrders;
    private final CardPaymentGateway paymentGateway;
    private final CardReservationSnapshotCodec snapshotCodec;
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
                            SessionStore sessions, OutboundRequests outbound,
                            TransactionBoundary tx,
                            RowLocker locker, ReceptionTokens receptionTokens, ReservationParameters parameters,
                            BankCalendar bankCalendar, Clock clock) {
        this.store = store;
        this.paymentOrders = paymentOrders;
        this.paymentGateway = paymentGateway;
        this.snapshotCodec = snapshotCodec;
        this.sessions = sessions;
        this.outbound = outbound;
        this.tx = tx;
        this.locker = locker;
        this.receptionTokens = receptionTokens;
        this.parameters = parameters;
        this.bankCalendar = bankCalendar;
        this.clock = clock;
    }

    public ReservationConfirmationResult confirmBankTransfer(String sessionId, long memberId,
                                                              ReservationBooking booking, String receiptToken) {
        if (sessionId == null || memberId < 1 || booking == null) {
            return new ReservationConfirmationResult.Rejected(
                ReservationConfirmationResult.Reason.INVALID_REQUEST);
        }
        var result = receptionTokens.execute(sessionId, BOOK_ACTION, receiptToken,
            () -> confirmBankTransferInTransaction(sessionId, memberId, booking));
        return result.orElseGet(() -> new ReservationConfirmationResult.Rejected(
            ReservationConfirmationResult.Reason.REQUEST_ALREADY_USED));
    }

    public ReservationConfirmationResult confirmCard(String sessionId, long memberId, ReservationBooking booking,
                                                       String paymentToken, String receiptToken) {
        if (sessionId == null || memberId < 1 || booking == null || paymentToken == null
            || paymentToken.isBlank() || paymentToken.length() > 4096) {
            return rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST);
        }
        var preparation = receptionTokens.execute(sessionId, CARD_ACTION, receiptToken,
            () -> prepareCardPayment(sessionId, memberId, booking));
        if (preparation.isEmpty()) {
            return rejected(ReservationConfirmationResult.Reason.REQUEST_ALREADY_USED);
        }
        CardPreparation prepared = preparation.get();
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
        if (order.reservationId() != null && order.reservationNo() != null) {
            return new ReservationConfirmationResult.Completed(order.reservationNo());
        }
        if (order.status() == PaymentOrderStatus.CANCELLED) {
            return new ReservationConfirmationResult.CardCancelled();
        }
        if (order.status() == PaymentOrderStatus.FAILED) {
            return new ReservationConfirmationResult.CardFailed(paymentOrderNo);
        }
        if (order.status() == PaymentOrderStatus.SUCCEEDED) {
            return cancelUnreservedCardPayment(order);
        }
        return handleCardResult(paymentOrderNo, inquire(paymentOrderNo));
    }

    public boolean cardPaymentBelongsTo(long memberId, String paymentOrderNo) {
        if (memberId < 1 || paymentOrderNo == null || paymentOrderNo.isBlank()) {
            return false;
        }
        return paymentOrders.find(paymentOrderNo)
            .map(order -> snapshotCodec.decode(order.reservationInput()).memberId() == memberId)
            .orElse(false);
    }

    public ReservationConfirmationResult cancelHold(String sessionId, long memberId, long holdId,
                                                     String receiptToken) {
        if (sessionId == null || memberId < 1 || holdId < 1) {
            return new ReservationConfirmationResult.Rejected(
                ReservationConfirmationResult.Reason.INVALID_REQUEST);
        }
        var result = receptionTokens.execute(sessionId, CANCEL_ACTION, receiptToken,
            () -> cancelHoldInTransaction(sessionId, memberId, holdId));
        return result.orElseGet(() -> new ReservationConfirmationResult.Rejected(
            ReservationConfirmationResult.Reason.REQUEST_ALREADY_USED));
    }

    public ReservationEntryStore.Completion completion(String reservationNo) {
        return store.findCompletion(reservationNo).orElse(null);
    }

    public ReservationEntryResult start(String sessionId, long memberId, long departureId,
                                        ReservationParty party, String receiptToken, boolean replaceExisting) {
        if (sessionId == null || memberId < 1 || departureId < 1 || party == null) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.INVALID_REQUEST, departureId);
        }
        try {
            return tx.required(() -> startInTransaction(
                sessionId, memberId, departureId, party, receiptToken, replaceExisting));
        } catch (RequestAlreadyUsed e) {
            return new ReservationEntryResult.Rejected(
                ReservationEntryResult.Reason.REQUEST_ALREADY_USED, departureId);
        } catch (ReplacementFailed e) {
            return new ReservationEntryResult.Rejected(e.reason, departureId);
        }
    }

    public ReservationEntryResult resume(String sessionId, long memberId, int infants) {
        if (sessionId == null || memberId < 1 || infants < 0 || infants > 9) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.INVALID_REQUEST, 0);
        }
        return tx.required(() -> {
            String sessionHash = SessionIds.hash(sessionId);
            var hold = store.findActiveHold(memberId).orElse(null);
            if (hold == null || hold.sessionHash() == null
                || !MessageDigest.isEqual(sessionHash.getBytes(StandardCharsets.UTF_8),
                    hold.sessionHash().getBytes(StandardCharsets.UTF_8))
                || !hold.expiresAt().isAfter(clock.instant())) {
                return new ReservationEntryResult.Rejected(
                    ReservationEntryResult.Reason.SESSION_EXPIRED, hold == null ? 0 : hold.departureId());
            }
            var member = store.findMember(memberId).orElse(null);
            var departure = store.findDeparture(hold.departureId()).orElse(null);
            if (member == null || !member.active()) {
                return new ReservationEntryResult.Rejected(
                    ReservationEntryResult.Reason.MEMBER_UNAVAILABLE, hold.departureId());
            }
            if (departure == null || departure.status() == DepartureStatus.DEPARTURE_CANCELLED) {
                return new ReservationEntryResult.Rejected(
                    ReservationEntryResult.Reason.DEPARTURE_UNAVAILABLE, hold.departureId());
            }
            ReservationParty party;
            try {
                party = new ReservationParty(hold.adultSeats(), hold.childSeats(), infants);
            } catch (IllegalArgumentException e) {
                return new ReservationEntryResult.Rejected(
                    ReservationEntryResult.Reason.INVALID_REQUEST, hold.departureId());
            }
            ParticipantType memberType = ParticipantType.atDeparture(member.birthDate(), departure.departureDate());
            if (partyCount(party, memberType) == 0) {
                return new ReservationEntryResult.Rejected(
                    ReservationEntryResult.Reason.INVALID_REQUEST, hold.departureId());
            }
            ReservationPrice price = ReservationPrice.calculate(
                departure.adultPrice(), departure.childPrice(), party);
            return started(hold.reservationHoldId(), hold.expiresAt(), member, memberType, departure, party, price);
        });
    }

    private ReservationEntryResult startInTransaction(String sessionId, long memberId, long departureId,
                                                        ReservationParty party, String receiptToken,
                                                        boolean replaceExisting) {
        String sessionHash = SessionIds.hash(sessionId);
        LockSession locks = new LockSession(locker);
        if (!locks.lock(new LockKey(LockTarget.MEMBER, memberId))) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.MEMBER_UNAVAILABLE, departureId);
        }
        var existingHold = store.findActiveHold(memberId).orElse(null);
        var departureLocks = new ArrayList<LockKey>();
        departureLocks.add(new LockKey(LockTarget.DEPARTURE, departureId));
        if (existingHold != null) {
            departureLocks.add(new LockKey(LockTarget.DEPARTURE, existingHold.departureId()));
        }
        if (!locks.lockAll(departureLocks).isEmpty()) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.DEPARTURE_UNAVAILABLE,
                departureId);
        }
        SessionStore.LockedSession session = sessions.lockForRequest(sessionHash).orElse(null);
        if (session == null) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.SESSION_EXPIRED, departureId);
        }
        if (session.status() != SessionStatus.ACTIVE || !Long.valueOf(memberId).equals(session.memberId())) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.SESSION_EXPIRED, departureId);
        }
        var expiredReason = SessionPolicy.expiredReason(session.lastActivityAt(), session.createdAt(), session.dbNow());
        if (expiredReason != null) {
            sessions.end(sessionHash, expiredReason, "visitor");
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.SESSION_EXPIRED, departureId);
        }

        var member = store.findMember(memberId).orElse(null);
        if (member == null || !member.active()) {
            return new ReservationEntryResult.Rejected(
                ReservationEntryResult.Reason.MEMBER_UNAVAILABLE, departureId);
        }
        var departure = store.findDeparture(departureId).orElse(null);
        int previouslyHeldSeats = existingHold != null && existingHold.departureId() == departureId
            ? existingHold.adultSeats() + existingHold.childSeats() : 0;
        LocalDate today = BusinessTime.today(clock);
        if (departure == null || departure.status() == DepartureStatus.DEPARTURE_CANCELLED
            || today.isAfter(parameters.bookingCutoff(departure.departureDate()))
            || departure.remainingSeats() + previouslyHeldSeats < party.seats()) {
            return new ReservationEntryResult.Rejected(
                ReservationEntryResult.Reason.DEPARTURE_UNAVAILABLE, departureId);
        }

        ParticipantType memberType;
        try {
            memberType = ParticipantType.atDeparture(member.birthDate(), departure.departureDate());
        } catch (IllegalArgumentException e) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.INVALID_REQUEST, departureId);
        }
        if (partyCount(party, memberType) == 0) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.INVALID_REQUEST, departureId);
        }
        ReservationPrice price;
        try {
            price = ReservationPrice.calculate(departure.adultPrice(), departure.childPrice(), party);
        } catch (IllegalArgumentException e) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.INVALID_REQUEST, departureId);
        }
        if (existingHold != null && !replaceExisting) {
            if (existingHold.inPayment()) {
                return new ReservationEntryResult.Rejected(
                    ReservationEntryResult.Reason.MEMBER_HOLD_EXISTS, departureId);
            }
            var oldDeparture = store.findDeparture(existingHold.departureId()).orElse(null);
            if (oldDeparture != null) {
                return new ReservationEntryResult.ExistingHold(
                    departureId, party, oldDeparture.tourName(), oldDeparture.departureDate());
            }
            return new ReservationEntryResult.Rejected(
                ReservationEntryResult.Reason.MEMBER_HOLD_EXISTS, departureId);
        }
        if (existingHold != null) {
            if (existingHold.inPayment() || !locks.lock(new LockKey(LockTarget.HOLD,
                    existingHold.reservationHoldId()))) {
                return new ReservationEntryResult.Rejected(
                    ReservationEntryResult.Reason.MEMBER_HOLD_EXISTS, departureId);
            }
            var currentHold = store.findActiveHold(memberId).orElse(null);
            if (currentHold == null || currentHold.reservationHoldId() != existingHold.reservationHoldId()
                || currentHold.inPayment()
                || !store.releaseHold(existingHold.reservationHoldId(), ACTOR_PREFIX + memberId)
                || !store.restoreSeats(existingHold.departureId(),
                    existingHold.adultSeats() + existingHold.childSeats(), ACTOR_PREFIX + memberId)) {
                throw new ReplacementFailed(ReservationEntryResult.Reason.MEMBER_HOLD_EXISTS);
            }
        }
        if (!store.takeSeats(departureId, party.seats(), ACTOR_PREFIX + memberId)) {
            if (existingHold != null) {
                throw new ReplacementFailed(ReservationEntryResult.Reason.SEATS_UNAVAILABLE);
            }
            return new ReservationEntryResult.Rejected(
                ReservationEntryResult.Reason.SEATS_UNAVAILABLE, departureId);
        }
        Instant expiresAt = session.lastActivityAt().plus(IDLE_SESSION_LIFETIME);
        Instant absoluteExpiry = session.createdAt().plus(ABSOLUTE_SESSION_LIFETIME);
        if (absoluteExpiry.isBefore(expiresAt)) {
            expiresAt = absoluteExpiry;
        }
        long holdId = store.createHold(memberId, departureId, party, sessionHash, expiresAt,
            ACTOR_PREFIX + memberId);

        if (!receptionTokens.consume(sessionId, START_ACTION, receiptToken)) {
            throw new RequestAlreadyUsed();
        }
        return started(holdId, expiresAt, member, memberType, departure, party, price);
    }

    private ReservationEntryResult.Started started(long holdId, Instant expiresAt, ReservationEntryStore.Member member,
                                                    ParticipantType memberType,
                                                    ReservationEntryStore.Departure departure,
                                                    ReservationParty party, ReservationPrice price) {
        LocalDate today = BusinessTime.today(clock);
        LocalDate paymentDeadline = parameters.paymentDeadline(today, departure.departureDate(), bankCalendar);
        boolean withinTransferPeriod = !today.isAfter(parameters.bankTransferCutoff(departure.departureDate()));
        int availableAccounts = withinTransferPeriod && !paymentDeadline.isBefore(today)
            ? store.availableAccountCount() : 0;
        boolean transferAvailable = withinTransferPeriod && !paymentDeadline.isBefore(today)
            && availableAccounts > 0;
        var memberView = new ReservationEntryResult.MemberView(member.memberId(), member.lastName(),
            member.firstName(), member.lastNameKana(), member.firstNameKana(), member.birthDate(),
            member.gender().name(), member.phone(), member.email(), memberType);
        return new ReservationEntryResult.Started(holdId, departure.departureId(), departure.tourName(),
            departure.departureDate(), departure.tourType(),
            departure.adultPrice(), departure.childPrice(), party, price, memberView, transferAvailable,
            paymentDeadline, transferError(today, paymentDeadline,
                withinTransferPeriod, availableAccounts), expiresAt);
    }

    private CardPreparation prepareCardPayment(String sessionId, long memberId, ReservationBooking booking) {
        String actor = ACTOR_PREFIX + memberId;
        var initialHold = store.findActiveHold(memberId).orElse(null);
        if (initialHold == null || initialHold.reservationHoldId() != booking.reservationHoldId()
            || initialHold.departureId() != booking.departureId()) {
            return CardPreparation.rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        String sessionHash = SessionIds.hash(sessionId);
        LockSession locks = new LockSession(locker);
        if (!locks.lock(new LockKey(LockTarget.MEMBER, memberId))
            || !locks.lock(new LockKey(LockTarget.DEPARTURE, initialHold.departureId()))
            || !locks.lock(new LockKey(LockTarget.SESSION, sessionHash))) {
            return CardPreparation.rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED);
        }
        SessionStore.LockedSession session = sessions.lockForRequest(sessionHash).orElse(null);
        if (!activeMemberSession(session, memberId)) {
            return CardPreparation.rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED);
        }
        var expiredReason = SessionPolicy.expiredReason(session.lastActivityAt(), session.createdAt(), session.dbNow());
        if (expiredReason != null) {
            sessions.end(sessionHash, expiredReason, "visitor");
            return CardPreparation.rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED);
        }
        if (!locks.lock(new LockKey(LockTarget.HOLD, initialHold.reservationHoldId()))) {
            return CardPreparation.rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        var hold = store.findActiveHold(memberId).orElse(null);
        if (hold == null || hold.reservationHoldId() != initialHold.reservationHoldId()
            || hold.inPayment() || hold.adultSeats() != booking.party().adults()
            || hold.childSeats() != booking.party().children() || !sameSession(sessionHash, hold.sessionHash())) {
            return CardPreparation.rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        var member = store.findMember(memberId).orElse(null);
        if (member == null || !member.active()) {
            return CardPreparation.rejected(ReservationConfirmationResult.Reason.MEMBER_UNAVAILABLE);
        }
        var departure = store.findDeparture(hold.departureId()).orElse(null);
        if (departure == null || departure.status() == DepartureStatus.DEPARTURE_CANCELLED
            || BusinessTime.today(clock).isAfter(parameters.bookingCutoff(departure.departureDate()))) {
            return CardPreparation.rejected(ReservationConfirmationResult.Reason.DEPARTURE_UNAVAILABLE);
        }
        if (!bookingMatchesMemberAndDeparture(booking, member, departure)) {
            return CardPreparation.rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST);
        }
        ReservationPrice price = ReservationPrice.calculate(departure.adultPrice(), departure.childPrice(),
            booking.party());
        CardPaymentOrderStore.Order previous = paymentOrders.latestForHold(hold.reservationHoldId()).orElse(null);
        String operationKey = previous == null ? UUID.randomUUID().toString() : previous.operationKey();
        if (previous != null) {
            if (previous.status() == PaymentOrderStatus.PENDING || previous.status() == PaymentOrderStatus.UNKNOWN
                || previous.status() == PaymentOrderStatus.SUCCEEDED) {
                return CardPreparation.result(new ReservationConfirmationResult.CardPending(
                    previous.paymentOrderNo()));
            }
            if (!locks.lock(new LockKey(LockTarget.PAYMENT_ORDER, previous.paymentOrderNo()))) {
                return CardPreparation.rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
            }
            previous = paymentOrders.find(previous.paymentOrderNo()).orElse(null);
            if (previous == null || previous.status() != PaymentOrderStatus.FAILED
                || paymentOrders.countByOperationKey(operationKey) >= 3) {
                return CardPreparation.rejected(ReservationConfirmationResult.Reason.REQUEST_ALREADY_USED);
            }
        }
        if (!store.setHoldInPayment(hold.reservationHoldId(), true, actor)) {
            return CardPreparation.rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        String orderNo = UUID.randomUUID().toString();
        var order = new CardPaymentOrderStore.Order(orderNo, operationKey, hold.reservationHoldId(), null,
            price.yen(), PaymentOrderStatus.PENDING, null,
            snapshotCodec.encode(new CardReservationSnapshot(memberId, booking)), null);
        if (!paymentOrders.create(order, actor)) {
            throw new IllegalStateException("決済注文を保存できませんでした");
        }
        return CardPreparation.order(order);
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
        if (result == null || result.status() == CardPaymentGateway.Status.UNKNOWN) {
            markCardUnknown(paymentOrderNo);
            return new ReservationConfirmationResult.CardPending(paymentOrderNo);
        }
        if (result.status() == CardPaymentGateway.Status.SUCCEEDED
            && (result.cardPaymentNo() == null || result.cardPaymentNo().isBlank())) {
            markCardUnknown(paymentOrderNo);
            return new ReservationConfirmationResult.CardPending(paymentOrderNo);
        }
        return switch (result.status()) {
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
            boolean canComplete = order.status() != PaymentOrderStatus.CANCELLED
                && hold != null && hold.inPayment() && member != null && member.active() && departure != null
                && departure.status() != DepartureStatus.DEPARTURE_CANCELLED
                && bookingMatchesMemberAndDeparture(booking, member, departure)
                && ReservationPrice.calculate(departure.adultPrice(), departure.childPrice(), booking.party())
                    .yen() == order.amount();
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
            if (order != null && order.reservationId() == null
                && order.status() != PaymentOrderStatus.CANCELLED && order.status() != PaymentOrderStatus.FAILED) {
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

    private ReservationConfirmationResult confirmBankTransferInTransaction(String sessionId, long memberId,
                                                                            ReservationBooking booking) {
        String actor = ACTOR_PREFIX + memberId;
        var initialHold = store.findActiveHold(memberId).orElse(null);
        if (initialHold == null || initialHold.reservationHoldId() != booking.reservationHoldId()
            || initialHold.departureId() != booking.departureId()) {
            return rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        String sessionHash = SessionIds.hash(sessionId);
        LockSession locks = new LockSession(locker);
        if (!locks.lock(new LockKey(LockTarget.MEMBER, memberId))) {
            return rejected(ReservationConfirmationResult.Reason.MEMBER_UNAVAILABLE);
        }
        if (!locks.lock(new LockKey(LockTarget.DEPARTURE, initialHold.departureId()))) {
            return rejected(ReservationConfirmationResult.Reason.DEPARTURE_UNAVAILABLE);
        }
        if (!locks.lock(new LockKey(LockTarget.SESSION, sessionHash))) {
            return rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED);
        }
        SessionStore.LockedSession session = sessions.lockForRequest(sessionHash).orElse(null);
        if (!activeMemberSession(session, memberId)) {
            return rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED);
        }
        var expiredReason = SessionPolicy.expiredReason(session.lastActivityAt(), session.createdAt(), session.dbNow());
        if (expiredReason != null) {
            sessions.end(sessionHash, expiredReason, "visitor");
            return rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED);
        }
        if (!locks.lock(new LockKey(LockTarget.HOLD, initialHold.reservationHoldId()))) {
            return rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        var hold = store.findActiveHold(memberId).orElse(null);
        if (hold == null || hold.reservationHoldId() != initialHold.reservationHoldId()
            || hold.departureId() != booking.departureId() || hold.inPayment()
            || hold.adultSeats() != booking.party().adults() || hold.childSeats() != booking.party().children()
            || hold.sessionHash() == null
            || !MessageDigest.isEqual(sessionHash.getBytes(StandardCharsets.US_ASCII),
                hold.sessionHash().getBytes(StandardCharsets.US_ASCII))) {
            return rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        var member = store.findMember(memberId).orElse(null);
        if (member == null || !member.active()) {
            return rejected(ReservationConfirmationResult.Reason.MEMBER_UNAVAILABLE);
        }
        var departure = store.findDeparture(hold.departureId()).orElse(null);
        if (departure == null) {
            return rejected(ReservationConfirmationResult.Reason.DEPARTURE_UNAVAILABLE);
        }
        if (!hold.expiresAt().isAfter(session.dbNow())) {
            releaseHold(hold, actor);
            return rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED);
        }
        LocalDate today = BusinessTime.today(clock);
        if (departure.status() == DepartureStatus.DEPARTURE_CANCELLED
            || today.isAfter(parameters.bookingCutoff(departure.departureDate()))) {
            releaseHold(hold, actor);
            return rejected(ReservationConfirmationResult.Reason.DEPARTURE_UNAVAILABLE);
        }
        if (!bookingMatchesMemberAndDeparture(booking, member, departure)) {
            return rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST);
        }
        LocalDate paymentDueDate = parameters.paymentDeadline(today, departure.departureDate(), bankCalendar);
        if (today.isAfter(parameters.bankTransferCutoff(departure.departureDate()))) {
            return transferUnavailable(MessageId.E_00011.id());
        }
        if (paymentDueDate.isBefore(today)) {
            return transferUnavailable(MessageId.E_00012.id());
        }
        if (!paymentDueDate.equals(booking.confirmedPaymentDeadline())) {
            return new ReservationConfirmationResult.TermsChanged();
        }

        Long virtualAccountId = lockAvailableAccount(locks);
        if (virtualAccountId == null) {
            return transferUnavailable(MessageId.E_00010.id());
        }
        ReservationPrice price = ReservationPrice.calculate(departure.adultPrice(), departure.childPrice(),
            booking.party());
        ReservationEntryStore.Reservation reservation = null;
        for (int attempt = 0; attempt < 5 && reservation == null; attempt++) {
            reservation = store.createReservation(ReservationNumbers.generate(), memberId, departure.departureId(),
                booking.party(), price.yen(), booking.contact(), PaymentMethod.BANK_TRANSFER, paymentDueDate, actor)
                .orElse(null);
        }
        if (reservation == null) {
            return rejected(ReservationConfirmationResult.Reason.RESERVATION_NUMBER_UNAVAILABLE);
        }

        List<ReservationEntryStore.Participant> participants = booking.participants().stream()
            .map(p -> new ReservationEntryStore.Participant(p.order(), p.type(), p.lastName(), p.firstName(),
                p.lastNameKana(), p.firstNameKana(), p.gender(), p.birthDate()))
            .toList();
        store.createParticipants(reservation.reservationId(), participants, actor);
        store.createUnpaidPayment(reservation.reservationId(), price.yen(), actor);
        if (!store.assignVirtualAccount(virtualAccountId, reservation.reservationId(), clock.instant(), actor)
            || !store.convertHold(hold.reservationHoldId(), actor)) {
            throw new IllegalStateException("予約・口座・仮押さえを一括確定できませんでした");
        }
        var completion = store.findCompletion(reservation.reservationNo())
            .orElseThrow(() -> new IllegalStateException("予約完了情報が見つかりません"));
        var representative = booking.participants().stream()
            .min(java.util.Comparator.comparingInt(ReservationBooking.Participant::order))
            .orElseThrow(() -> new IllegalStateException("予約代表者が見つかりません"));
        outbound.record(NewOutboundRequest.mail("reservation-confirmed:" + reservation.reservationId(),
            OutboundMailPayload.json("template", "M-00003", "reservationId", reservation.reservationId(),
                "to", booking.contact().email(), "representativeName",
                representative.lastName() + representative.firstName(), "reservationNo", reservation.reservationNo(),
                "tourName", departure.tourName(), "departureDate", departure.departureDate().toString(),
                "participantCount", booking.party().totalParticipants(), "totalPrice", price.yen(),
                "accountNumber", completion.accountNumber(), "paymentDueDate",
                completion.paymentDueDate().toString())), actor);
        return new ReservationConfirmationResult.Completed(reservation.reservationNo());
    }

    private ReservationConfirmationResult cancelHoldInTransaction(String sessionId, long memberId, long holdId) {
        String actor = ACTOR_PREFIX + memberId;
        var initialHold = store.findActiveHold(memberId).orElse(null);
        if (initialHold == null || initialHold.reservationHoldId() != holdId) {
            return rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        String sessionHash = SessionIds.hash(sessionId);
        LockSession locks = new LockSession(locker);
        if (!locks.lock(new LockKey(LockTarget.MEMBER, memberId))
            || !locks.lock(new LockKey(LockTarget.DEPARTURE, initialHold.departureId()))
            || !locks.lock(new LockKey(LockTarget.SESSION, sessionHash))) {
            return rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED);
        }
        SessionStore.LockedSession session = sessions.lockForRequest(sessionHash).orElse(null);
        if (!activeMemberSession(session, memberId)
            || SessionPolicy.expiredReason(session.lastActivityAt(), session.createdAt(), session.dbNow()) != null) {
            return rejected(ReservationConfirmationResult.Reason.SESSION_EXPIRED);
        }
        if (!locks.lock(new LockKey(LockTarget.HOLD, holdId))) {
            return rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        var currentHold = store.findActiveHold(memberId).orElse(null);
        if (currentHold == null || currentHold.reservationHoldId() != holdId || currentHold.inPayment()
            || !sameSession(sessionHash, currentHold.sessionHash())) {
            return rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        releaseHold(currentHold, actor);
        return new ReservationConfirmationResult.Cancelled();
    }

    private Long lockAvailableAccount(LockSession locks) {
        for (long accountId : store.availableAccountIds()) {
            if (locks.lock(new LockKey(LockTarget.VIRTUAL_ACCOUNT, accountId))
                && store.accountAvailable(accountId)) {
                return accountId;
            }
        }
        return null;
    }

    private void releaseHold(ReservationEntryStore.ActiveHold hold, String actor) {
        int seats = hold.adultSeats() + hold.childSeats();
        if (!store.releaseHoldAndRestoreSeats(hold.reservationHoldId(), hold.departureId(), seats, actor)) {
            throw new IllegalStateException("仮押さえの解放と残席の復元を一括実行できませんでした");
        }
    }

    private static boolean bookingMatchesMemberAndDeparture(ReservationBooking booking,
                                                             ReservationEntryStore.Member member,
                                                             ReservationEntryStore.Departure departure) {
        if (booking.party().seats() < 1
            || booking.party().seats() != booking.participants().stream()
                .filter(p -> p.type() != ParticipantType.INFANT).count()
            || booking.party().infants() != booking.participants().stream()
                .filter(p -> p.type() == ParticipantType.INFANT).count()) {
            return false;
        }
        ParticipantType memberType;
        try {
            memberType = ParticipantType.atDeparture(member.birthDate(), departure.departureDate());
        } catch (IllegalArgumentException e) {
            return false;
        }
        ReservationBooking.Participant first = booking.participants().get(0);
        if (first.order() != 1 || first.type() != memberType || !first.lastName().equals(member.lastName())
            || !first.firstName().equals(member.firstName()) || !first.lastNameKana().equals(member.lastNameKana())
            || !first.firstNameKana().equals(member.firstNameKana()) || first.gender() != member.gender()
            || !first.birthDate().equals(member.birthDate())) {
            return false;
        }
        int adults = 0;
        int children = 0;
        int infants = 0;
        for (int i = 0; i < booking.participants().size(); i++) {
            ReservationBooking.Participant participant = booking.participants().get(i);
            if (participant.order() != i + 1) {
                return false;
            }
            try {
                if (ParticipantType.atDeparture(participant.birthDate(), departure.departureDate())
                    != participant.type()) {
                    return false;
                }
            } catch (IllegalArgumentException e) {
                return false;
            }
            switch (participant.type()) {
                case ADULT -> adults++;
                case CHILD -> children++;
                case INFANT -> infants++;
            }
        }
        return adults == booking.party().adults() && children == booking.party().children()
            && infants == booking.party().infants();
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

    private static ReservationConfirmationResult transferUnavailable(String messageId) {
        return new ReservationConfirmationResult.TransferUnavailable(messageId);
    }

    private static String transferError(LocalDate today, LocalDate paymentDeadline,
                                        boolean withinTransferPeriod, int availableAccounts) {
        if (!withinTransferPeriod) {
            return MessageId.E_00011.id();
        }
        if (paymentDeadline.isBefore(today)) {
            return MessageId.E_00012.id();
        }
        return availableAccounts == 0 ? MessageId.E_00006.id() : null;
    }

    private static int partyCount(ReservationParty party, ParticipantType type) {
        return switch (type) {
            case ADULT -> party.adults();
            case CHILD -> party.children();
            case INFANT -> party.infants();
        };
    }

    private static final class RequestAlreadyUsed extends RuntimeException {
    }

    private static final class ReplacementFailed extends RuntimeException {
        private final ReservationEntryResult.Reason reason;

        private ReplacementFailed(ReservationEntryResult.Reason reason) {
            this.reason = reason;
        }
    }

    private record CardPreparation(CardPaymentOrderStore.Order order, ReservationConfirmationResult result) {
        private static CardPreparation order(CardPaymentOrderStore.Order order) {
            return new CardPreparation(order, null);
        }

        private static CardPreparation result(ReservationConfirmationResult result) {
            return new CardPreparation(null, result);
        }

        private static CardPreparation rejected(ReservationConfirmationResult.Reason reason) {
            return result(new ReservationConfirmationResult.Rejected(reason));
        }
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
