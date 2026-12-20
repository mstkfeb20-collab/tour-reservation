package com.example.application.reservation;

import com.example.application.session.ReceptionTokens;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.code.DepartureStatus;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.SessionStatus;
import com.example.domain.lock.RowLocker;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationHold;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.ReservationPrice;
import com.example.domain.session.SessionIds;
import com.example.domain.session.SessionPolicy;
import com.example.domain.session.SessionStore;
import com.example.domain.time.BankCalendar;
import com.example.domain.time.BusinessTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import com.example.application.log.AppLogger;

public final class StartReservationHold {
    private static final String ACTOR_PREFIX = "member:";
    private static final Duration IDLE_SESSION_LIFETIME = Duration.ofMinutes(30);
    private static final Duration ABSOLUTE_SESSION_LIFETIME = Duration.ofHours(12);

    private final ReservationEntryStore store;
    private final SessionStore sessions;
    private final TransactionBoundary tx;
    private final RowLocker locker;
    private final ReceptionTokens receptionTokens;
    private final ReservationParameters parameters;
    private final BankCalendar bankCalendar;
    private final Clock clock;
    private final ReservationEntryView view;

    public StartReservationHold(ReservationEntryStore store, SessionStore sessions, TransactionBoundary tx,
                                RowLocker locker, ReceptionTokens receptionTokens, ReservationParameters parameters,
                                BankCalendar bankCalendar, Clock clock) {
        this(store, sessions, tx, locker, receptionTokens, parameters, bankCalendar, clock, null);
    }

    public StartReservationHold(ReservationEntryStore store, SessionStore sessions, TransactionBoundary tx,
                                RowLocker locker, ReceptionTokens receptionTokens, ReservationParameters parameters,
                                BankCalendar bankCalendar, Clock clock, AppLogger appLogger) {
        this.store = store;
        this.sessions = sessions;
        this.tx = tx;
        this.locker = locker;
        this.receptionTokens = receptionTokens;
        this.parameters = parameters;
        this.bankCalendar = bankCalendar;
        this.clock = clock;
        this.view = new ReservationEntryView(store, parameters, bankCalendar, clock, appLogger);
    }

    public ReservationEntryResult start(String sessionId, long memberId, long departureId,
                                         ReservationParty party, String receiptToken, boolean replaceExisting) {
        if (sessionId == null || memberId < 1 || departureId < 1 || party == null
            || !party.isWithin(parameters.maxPartySize())) {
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

    private ReservationEntryResult startInTransaction(String sessionId, long memberId, long departureId,
                                                        ReservationParty party, String receiptToken,
                                                        boolean replaceExisting) {
        String sessionHash = SessionIds.hash(sessionId);
        ReservationLocks locks = new ReservationLocks(locker);
        var acquired = locks.start(memberId, departureId, sessionHash, store, sessions);
        if (acquired.failed() != null) {
            return new ReservationEntryResult.Rejected(switch (acquired.failed()) {
                case MEMBER -> ReservationEntryResult.Reason.MEMBER_UNAVAILABLE;
                case DEPARTURE -> ReservationEntryResult.Reason.DEPARTURE_UNAVAILABLE;
                default -> ReservationEntryResult.Reason.SESSION_EXPIRED;
            }, departureId);
        }
        var existingHold = acquired.existingHold();
        SessionStore.LockedSession session = acquired.session();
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
            memberType = ParticipantType.atDeparture(member.birthDate(), departure.departureDate(),
                parameters.adultMinAge(), parameters.childMinAge());
        } catch (IllegalArgumentException e) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.INVALID_REQUEST, departureId);
        }
        if (party.count(memberType) == 0) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.INVALID_REQUEST, departureId);
        }
        ReservationPrice price;
        try {
            price = ReservationPrice.calculate(departure.adultPrice(), departure.childPrice(), party);
        } catch (IllegalArgumentException e) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.INVALID_REQUEST, departureId);
        }
        if (existingHold != null && !replaceExisting) {
            if (!ReservationHold.from(existingHold.inPayment()).canRelease()) {
                return new ReservationEntryResult.Rejected(
                    ReservationEntryResult.Reason.PAYMENT_IN_PROGRESS, departureId);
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
            if (!ReservationHold.from(existingHold.inPayment()).canRelease()
                || !locks.hold(existingHold.reservationHoldId())) {
                return new ReservationEntryResult.Rejected(
                    existingHold.inPayment()
                        ? ReservationEntryResult.Reason.PAYMENT_IN_PROGRESS
                        : ReservationEntryResult.Reason.MEMBER_HOLD_EXISTS,
                    departureId);
            }
            var currentHold = store.findActiveHold(memberId).orElse(null);
            if (currentHold == null || currentHold.reservationHoldId() != existingHold.reservationHoldId()
                || !ReservationHold.from(currentHold.inPayment()).canRelease()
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
        if (!receptionTokens.consume(sessionId, ReservationActions.START, receiptToken)) {
            throw new RequestAlreadyUsed();
        }
        return view.started(holdId, expiresAt, member, memberType, departure, party, price);
    }

    private static final class RequestAlreadyUsed extends RuntimeException {
    }

    private static final class ReplacementFailed extends RuntimeException {
        private final ReservationEntryResult.Reason reason;

        private ReplacementFailed(ReservationEntryResult.Reason reason) {
            this.reason = reason;
        }
    }
}
