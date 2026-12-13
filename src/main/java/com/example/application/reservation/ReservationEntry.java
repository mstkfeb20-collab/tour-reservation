package com.example.application.reservation;

import com.example.application.session.ReceptionTokens;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.code.DepartureStatus;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.SessionStatus;
import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockSession;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import com.example.domain.message.MessageId;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.ReservationPrice;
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

/** SC-02からの仮押さえ作成と予約入力情報の組み立て。 */
public final class ReservationEntry {

    public static final String START_ACTION = "RESERVATION_START";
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

    public ReservationEntry(ReservationEntryStore store, SessionStore sessions, TransactionBoundary tx,
                            RowLocker locker, ReceptionTokens receptionTokens, ReservationParameters parameters,
                            BankCalendar bankCalendar, Clock clock) {
        this.store = store;
        this.sessions = sessions;
        this.tx = tx;
        this.locker = locker;
        this.receptionTokens = receptionTokens;
        this.parameters = parameters;
        this.bankCalendar = bankCalendar;
        this.clock = clock;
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
            departure.departureDate(),
            departure.adultPrice(), departure.childPrice(), party, price, memberView, transferAvailable,
            paymentDeadline, transferError(today, paymentDeadline,
                withinTransferPeriod, availableAccounts), expiresAt);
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
}
