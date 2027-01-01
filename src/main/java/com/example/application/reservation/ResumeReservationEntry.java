package com.example.application.reservation;

import com.example.application.tx.TransactionBoundary;
import com.example.domain.code.DepartureStatus;
import com.example.domain.code.ParticipantType;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.ReservationPrice;
import com.example.domain.reservation.ReservationQuote;
import com.example.domain.session.SessionIds;
import com.example.domain.time.BankCalendar;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import com.example.application.log.AppLogger;

public final class ResumeReservationEntry {
    private final ReservationEntryStore store;
    private final TransactionBoundary tx;
    private final Clock clock;
    private final ReservationParameters parameters;
    private final ReservationEntryView view;

    public ResumeReservationEntry(ReservationEntryStore store, TransactionBoundary tx, Clock clock,
                                  ReservationParameters parameters, BankCalendar calendar, AppLogger appLogger) {
        this.store = store;
        this.tx = tx;
        this.clock = clock;
        this.parameters = parameters;
        this.view = new ReservationEntryView(store, parameters, calendar, clock, appLogger);
    }

    public ReservationEntryResult resume(String sessionId, long memberId, int infants) {
        return resume(sessionId, memberId, infants, null);
    }

    public ReservationEntryResult resume(String sessionId, long memberId, int infants, ReservationQuote quote) {
        if (sessionId == null || memberId < 1 || infants < 0 || infants > parameters.maxPartySize()) {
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
                if (!party.isWithin(parameters.maxPartySize())) {
                    throw new IllegalArgumentException("予約人数が正しくありません");
                }
            } catch (IllegalArgumentException e) {
                return new ReservationEntryResult.Rejected(
                    ReservationEntryResult.Reason.INVALID_REQUEST, hold.departureId());
            }
            ParticipantType memberType = ParticipantType.atDeparture(member.birthDate(), departure.departureDate(),
                parameters.adultMinAge(), parameters.childMinAge());
            if (party.count(memberType) == 0) {
                return new ReservationEntryResult.Rejected(
                    ReservationEntryResult.Reason.INVALID_REQUEST, hold.departureId());
            }
            if (quote != null && (quote.holdId() != hold.reservationHoldId()
                || quote.departureId() != departure.departureId() || !quote.party().equals(party))) {
                return new ReservationEntryResult.Rejected(
                    ReservationEntryResult.Reason.INVALID_REQUEST, hold.departureId());
            }
            ReservationPrice price = quote == null
                ? ReservationPrice.calculate(departure.adultPrice(), departure.childPrice(), party)
                : new ReservationPrice(quote.amounts().inclusive());
            return view.started(hold.reservationHoldId(), hold.expiresAt(), member, memberType, departure, party, price);
        });
    }
}
