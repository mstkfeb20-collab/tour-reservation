package com.example.application.reservation;

import com.example.domain.code.ParticipantType;
import com.example.domain.message.MessageId;
import com.example.domain.reservation.ReservationConfirmationTerms;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.ReservationPrice;
import com.example.domain.time.BankCalendar;
import com.example.domain.time.BusinessTime;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;

final class ReservationEntryView {
    private final ReservationEntryStore store;
    private final ReservationParameters parameters;
    private final BankCalendar bankCalendar;
    private final Clock clock;

    ReservationEntryView(ReservationEntryStore store, ReservationParameters parameters,
                         BankCalendar bankCalendar, Clock clock) {
        this.store = store;
        this.parameters = parameters;
        this.bankCalendar = bankCalendar;
        this.clock = clock;
    }

    ReservationEntryResult.Started started(long holdId, Instant expiresAt, ReservationEntryStore.Member member,
                                           ParticipantType memberType, ReservationEntryStore.Departure departure,
                                           ReservationParty party, ReservationPrice price) {
        LocalDate today = BusinessTime.today(clock);
        LocalDate deadline = parameters.paymentDeadline(today, departure.departureDate(), bankCalendar);
        boolean withinPeriod = !today.isAfter(parameters.bankTransferCutoff(departure.departureDate()));
        var terms = ReservationConfirmationTerms.evaluate(today, deadline, withinPeriod, false);
        // 期限の判定に通った場合だけ口座数を問い合わせる。
        if (terms == ReservationConfirmationTerms.NO_ACCOUNT && store.availableAccountCount() > 0) {
            terms = ReservationConfirmationTerms.AVAILABLE;
        }
        var memberView = new ReservationEntryResult.MemberView(member.memberId(), member.lastName(),
            member.firstName(), member.lastNameKana(), member.firstNameKana(), member.birthDate(),
            member.gender().name(), member.phone(), member.email(), memberType);
        String error = switch (terms) {
            case SELECTION_CLOSED -> MessageId.E_00011.id();
            case DEADLINE_PASSED -> MessageId.E_00012.id();
            case NO_ACCOUNT -> MessageId.E_00006.id();
            case AVAILABLE -> null;
        };
        return new ReservationEntryResult.Started(holdId, departure.departureId(), departure.tourName(),
            departure.departureDate(), departure.tourType(), departure.adultPrice(), departure.childPrice(),
            party, price, memberView, terms == ReservationConfirmationTerms.AVAILABLE, deadline, error, expiresAt);
    }
}
