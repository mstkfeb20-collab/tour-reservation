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
import com.example.application.log.AppLogger;
import com.example.domain.log.MonitoredEvent;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import org.slf4j.MDC;

final class ReservationEntryView {
    private final ReservationEntryStore store;
    private final ReservationParameters parameters;
    private final BankCalendar bankCalendar;
    private final Clock clock;
    private final AppLogger appLogger;

    ReservationEntryView(ReservationEntryStore store, ReservationParameters parameters,
                         BankCalendar bankCalendar, Clock clock, AppLogger appLogger) {
        this.store = store;
        this.parameters = parameters;
        this.bankCalendar = bankCalendar;
        this.clock = clock;
        this.appLogger = Objects.requireNonNull(appLogger);
    }

    ReservationEntryResult.Started started(long holdId, Instant expiresAt, ReservationEntryStore.Member member,
                                           ParticipantType memberType, ReservationEntryStore.Departure departure,
                                           ReservationParty party, ReservationPrice price) {
        LocalDate today = BusinessTime.today(clock);
        boolean withinPeriod = !today.isAfter(parameters.bankTransferCutoff(departure.departureDate()));
        LocalDate deadline = null;
        ReservationConfirmationTerms terms;
        if (!withinPeriod) {
            terms = ReservationConfirmationTerms.SELECTION_CLOSED;
        } else {
            deadline = parameters.paymentDeadline(today, departure.departureDate(), bankCalendar);
            boolean calendarMissing = parameters.calendarMissing(today, departure.departureDate(), bankCalendar);
            if (calendarMissing) {
                appLogger.monitored(MonitoredEvent.BANK_CALENDAR_MISSING, MDC.get("correlationId"), "S-22-006",
                    "result=E-00014", null);
            }
            terms = ReservationConfirmationTerms.evaluate(today, deadline, true, calendarMissing, false);
        }
        // 期限の判定に通った場合だけ口座数を問い合わせる。
        if (terms == ReservationConfirmationTerms.NO_ACCOUNT && store.availableAccountCount() > 0) {
            terms = ReservationConfirmationTerms.AVAILABLE;
        }
        var memberView = new ReservationEntryResult.MemberView(member.memberId(), member.lastName(),
            member.firstName(), member.lastNameKana(), member.firstNameKana(), member.birthDate(),
            member.gender().name(), member.phone(), member.email(), memberType);
        String error = switch (terms) {
            case SELECTION_CLOSED -> MessageId.E_00011.id();
            case CALENDAR_MISSING -> MessageId.E_00014.id();
            case DEADLINE_PASSED -> MessageId.E_00012.id();
            case NO_ACCOUNT -> MessageId.E_00006.id();
            case AVAILABLE -> null;
        };
        return new ReservationEntryResult.Started(holdId, departure.departureId(), departure.tourName(),
            departure.departureDate(), departure.tourType(), departure.adultPrice(), departure.childPrice(),
            party, price, memberView, terms == ReservationConfirmationTerms.AVAILABLE, deadline, error, expiresAt);
    }
}
