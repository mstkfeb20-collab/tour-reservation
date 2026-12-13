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
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.ReservationPrice;
import com.example.domain.security.ReceptionTokenStore;
import com.example.domain.session.SessionIds;
import com.example.domain.session.SessionPolicy;
import com.example.domain.session.SessionStore;
import com.example.domain.time.BankCalendar;
import com.example.domain.time.BusinessTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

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
                                        ReservationParty party, String receiptToken) {
        if (sessionId == null || memberId < 1 || departureId < 1 || party == null) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.INVALID_REQUEST, departureId);
        }
        try {
            return tx.required(() -> startInTransaction(sessionId, memberId, departureId, party, receiptToken));
        } catch (RequestAlreadyUsed e) {
            return new ReservationEntryResult.Rejected(
                ReservationEntryResult.Reason.REQUEST_ALREADY_USED, departureId);
        }
    }

    private ReservationEntryResult startInTransaction(String sessionId, long memberId, long departureId,
                                                        ReservationParty party, String receiptToken) {
        String sessionHash = SessionIds.hash(sessionId);
        LockSession locks = new LockSession(locker);
        if (!locks.lock(new LockKey(LockTarget.MEMBER, memberId))
            || !locks.lock(new LockKey(LockTarget.DEPARTURE, departureId))) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.MEMBER_UNAVAILABLE, departureId);
        }
        SessionStore.LockedSession session = sessions.lockForRequest(sessionHash).orElse(null);
        if (!locks.lock(new LockKey(LockTarget.SESSION, sessionHash)) || session == null) {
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
        LocalDate today = BusinessTime.today(clock);
        if (departure == null || departure.status() == DepartureStatus.DEPARTURE_CANCELLED
            || today.isAfter(parameters.bookingCutoff(departure.departureDate()))
            || departure.remainingSeats() < party.seats()) {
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
        if (store.findActiveHold(memberId).isPresent()) {
            return new ReservationEntryResult.Rejected(
                ReservationEntryResult.Reason.MEMBER_HOLD_EXISTS, departureId);
        }

        ReservationPrice price;
        try {
            price = ReservationPrice.calculate(departure.adultPrice(), departure.childPrice(), party);
        } catch (IllegalArgumentException e) {
            return new ReservationEntryResult.Rejected(ReservationEntryResult.Reason.INVALID_REQUEST, departureId);
        }
        LocalDate paymentDeadline = parameters.paymentDeadline(today, departure.departureDate(), bankCalendar);
        boolean withinTransferPeriod = !today.isAfter(parameters.bankTransferCutoff(departure.departureDate()));
        String transferError = null;
        int availableAccounts = withinTransferPeriod && !paymentDeadline.isBefore(today)
            ? store.availableAccountCount() : 0;
        boolean transferAvailable = withinTransferPeriod && !paymentDeadline.isBefore(today)
            && availableAccounts > 0;
        if (!withinTransferPeriod) {
            transferError = "E-00011";
        } else if (paymentDeadline.isBefore(today)) {
            transferError = "E-00012";
        } else if (availableAccounts == 0) {
            transferError = "E-00006";
        }

        if (!store.takeSeats(departureId, party.seats(), ACTOR_PREFIX + memberId)) {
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
        var memberView = new ReservationEntryResult.MemberView(member.memberId(), member.lastName(),
            member.firstName(), member.lastNameKana(), member.firstNameKana(), member.birthDate(),
            member.gender().name(), member.phone(), member.email(), memberType);
        return new ReservationEntryResult.Started(holdId, departure.tourName(), departure.departureDate(),
            departure.adultPrice(), departure.childPrice(), party, price, memberView, transferAvailable,
            paymentDeadline, transferError, expiresAt);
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
}
