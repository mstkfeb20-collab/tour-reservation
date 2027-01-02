package com.example.application.reservation;

import com.example.application.outbound.OutboundMailPayload;
import com.example.application.outbound.OutboundRequests;
import com.example.application.session.ReceptionTokens;
import com.example.domain.code.DepartureStatus;
import com.example.domain.code.PaymentMethod;
import com.example.domain.code.SessionStatus;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import com.example.domain.message.MessageId;
import com.example.domain.outbound.NewOutboundRequest;
import com.example.domain.reservation.ReservationConfirmationTerms;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationHold;
import com.example.domain.reservation.ReservationNumbers;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.ReservationParticipants;
import com.example.domain.reservation.ReservationQuote;
import com.example.domain.session.SessionIds;
import com.example.domain.session.SessionPolicy;
import com.example.domain.session.SessionStore;
import com.example.domain.time.BankCalendar;
import com.example.domain.time.BusinessTime;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import com.example.application.log.AppLogger;
import com.example.domain.log.MonitoredEvent;
import java.util.Objects;
import org.slf4j.MDC;

public final class ConfirmBankReservation {
    private static final String ACTOR_PREFIX = "member:";

    private final ReservationEntryStore store;
    private final SessionStore sessions;
    private final OutboundRequests outbound;
    private final RowLocker locker;
    private final ReceptionTokens receptionTokens;
    private final ReservationParameters parameters;
    private final BankCalendar bankCalendar;
    private final Clock clock;
    private final AppLogger appLogger;

    public ConfirmBankReservation(ReservationEntryStore store, SessionStore sessions, OutboundRequests outbound,
                                  RowLocker locker, ReceptionTokens receptionTokens,
                                  ReservationParameters parameters, BankCalendar bankCalendar, Clock clock,
                                  AppLogger appLogger) {
        this.store = store;
        this.sessions = sessions;
        this.outbound = outbound;
        this.locker = locker;
        this.receptionTokens = receptionTokens;
        this.parameters = parameters;
        this.bankCalendar = bankCalendar;
        this.clock = clock;
        this.appLogger = Objects.requireNonNull(appLogger);
    }

    public ReservationConfirmationResult confirmBankTransfer(String sessionId, long memberId,
                                                              ReservationBooking booking, String receiptToken) {
        if (sessionId == null || memberId < 1 || booking == null || booking.confirmedPaymentDeadline() == null) {
            return rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST);
        }
        var result = receptionTokens.executeQuoted(sessionId, ReservationActions.BOOK, receiptToken,
            quote -> confirmInTransaction(sessionId, memberId, booking, quote));
        return result.orElseGet(() -> rejected(ReservationConfirmationResult.Reason.REQUEST_ALREADY_USED));
    }

    private ReservationConfirmationResult confirmInTransaction(String sessionId, long memberId,
                                                                 ReservationBooking booking, ReservationQuote quote) {
        if (quote.holdId() != booking.reservationHoldId() || quote.departureId() != booking.departureId()
            || !quote.party().equals(booking.party())) {
            return rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST);
        }
        String actor = ACTOR_PREFIX + memberId;
        var initialHold = store.findActiveHold(memberId).orElse(null);
        if (initialHold == null || initialHold.reservationHoldId() != booking.reservationHoldId()
            || initialHold.departureId() != booking.departureId()) {
            return rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        String sessionHash = SessionIds.hash(sessionId);
        ReservationLocks locks = new ReservationLocks(locker);
        LockTarget failed = locks.request(memberId, initialHold.departureId(), sessionHash);
        if (failed != null) {
            return rejected(switch (failed) {
                case MEMBER -> ReservationConfirmationResult.Reason.MEMBER_UNAVAILABLE;
                case DEPARTURE -> ReservationConfirmationResult.Reason.DEPARTURE_UNAVAILABLE;
                default -> ReservationConfirmationResult.Reason.SESSION_EXPIRED;
            });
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
        if (!locks.hold(initialHold.reservationHoldId())) {
            return rejected(ReservationConfirmationResult.Reason.HOLD_UNAVAILABLE);
        }
        var hold = store.findActiveHold(memberId).orElse(null);
        if (hold == null || hold.reservationHoldId() != initialHold.reservationHoldId()
            || hold.departureId() != booking.departureId()
            || !ReservationHold.from(hold.inPayment()).canConfirm()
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
        if (today.isAfter(parameters.bookingCutoff(departure.departureDate()))) {
            releaseHold(hold, actor);
            return rejected(ReservationConfirmationResult.Reason.BOOKING_CLOSED);
        }
        if (today.isAfter(parameters.bankTransferCutoff(departure.departureDate()))) {
            return transferUnavailable(MessageId.E_00011.id());
        }
        if (departure.status() == DepartureStatus.DEPARTURE_CANCELLED) {
            releaseHold(hold, actor);
            return rejected(ReservationConfirmationResult.Reason.DEPARTURE_UNAVAILABLE);
        }
        if (!bookingMatchesMemberAndDeparture(booking, member, departure)) {
            return rejected(ReservationConfirmationResult.Reason.INVALID_REQUEST);
        }
        LocalDate paymentDueDate = parameters.paymentDeadline(today, departure.departureDate(), bankCalendar);
        boolean calendarMissing = parameters.calendarMissing(today, departure.departureDate(), bankCalendar);
        if (calendarMissing) {
            appLogger.monitored(MonitoredEvent.BANK_CALENDAR_MISSING, MDC.get("correlationId"), "S-22-006",
                "result=E-00014", null);
        }
        var terms = ReservationConfirmationTerms.evaluate(today, paymentDueDate, true, calendarMissing, true);
        if (terms != ReservationConfirmationTerms.AVAILABLE) {
            return transferUnavailable(transferError(terms));
        }
        if (!paymentDueDate.equals(booking.confirmedPaymentDeadline())) {
            return new ReservationConfirmationResult.TermsChanged();
        }
        Long virtualAccountId = locks.availableAccount(store);
        if (virtualAccountId == null) {
            return transferUnavailable(MessageId.E_00010.id());
        }
        ReservationEntryStore.Reservation reservation = null;
        for (int attempt = 0; attempt < 5 && reservation == null; attempt++) {
            reservation = store.createReservation(ReservationNumbers.generate(), memberId, departure.departureId(),
                booking.party(), quote, booking.contact(), PaymentMethod.BANK_TRANSFER, paymentDueDate, actor)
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
        store.createUnpaidPayment(reservation.reservationId(), quote.amounts().inclusive(), actor);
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
                "participantCount", booking.party().totalParticipants(), "totalPrice", quote.amounts().inclusive(),
                "taxAmount", quote.amounts().tax(),
                "accountNumber", completion.accountNumber(), "paymentDueDate",
                completion.paymentDueDate().toString())), actor);
        return new ReservationConfirmationResult.Completed(reservation.reservationNo());
    }

    private void releaseHold(ReservationEntryStore.ActiveHold hold, String actor) {
        int seats = hold.adultSeats() + hold.childSeats();
        if (!store.releaseHoldAndRestoreSeats(hold.reservationHoldId(), hold.departureId(), seats, actor)) {
            throw new IllegalStateException("仮押さえの解放と残席の復元を一括実行できませんでした");
        }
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

    private static ReservationConfirmationResult rejected(ReservationConfirmationResult.Reason reason) {
        return new ReservationConfirmationResult.Rejected(reason);
    }

    private static ReservationConfirmationResult transferUnavailable(String messageId) {
        return new ReservationConfirmationResult.TransferUnavailable(messageId);
    }

    private static String transferError(ReservationConfirmationTerms terms) {
        return switch (terms) {
            case SELECTION_CLOSED -> MessageId.E_00011.id();
            case CALENDAR_MISSING -> MessageId.E_00014.id();
            case DEADLINE_PASSED -> MessageId.E_00012.id();
            case NO_ACCOUNT -> MessageId.E_00006.id();
            case AVAILABLE -> null;
        };
    }
}
