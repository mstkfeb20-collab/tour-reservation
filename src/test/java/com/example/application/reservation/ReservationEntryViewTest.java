package com.example.application.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.example.application.log.AppLogger;
import com.example.application.log.LogSink;
import com.example.domain.code.DepartureStatus;
import com.example.domain.code.Gender;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.TourType;
import com.example.domain.log.LogLevel;
import com.example.domain.log.MonitoredEvent;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.ReservationPrice;
import com.example.domain.time.BankCalendar;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

@Tag("REQ-22006")
class ReservationEntryViewTest {
    private static final ReservationParameters PARAMETERS =
        new ReservationParameters(10, 21, 7, 15, 14, 12, 3, 9);
    private static final ReservationParty PARTY = new ReservationParty(1, 0, 0);

    @Test
    @Tag("S-26-006/D-15001/18")
    void missingCalendarLogsOnceWithRequestCorrelationId() {
        LogSink sink = mock(LogSink.class);
        AppLogger logger = new AppLogger(sink, Clock.fixed(Instant.EPOCH, ZoneId.of("UTC")));
        Clock clock = Clock.fixed(Instant.parse("2027-12-26T03:00:00Z"), ZoneId.of("Asia/Tokyo"));
        BankCalendar calendar = new BankCalendar(date -> date.equals(LocalDate.of(2027, 1, 1)));
        ReservationEntryView view = new ReservationEntryView(
            mock(ReservationEntryStore.class), PARAMETERS, calendar, clock, logger);

        MDC.put("correlationId", "request-123");
        try {
            ReservationEntryResult.Started result = view.started(1, clock.instant().plusSeconds(600),
                member(), ParticipantType.ADULT, departure(LocalDate.of(2028, 1, 17)), PARTY,
                ReservationPrice.calculate(30000, 20000, PARTY));

            assertThat(result.bankTransferAvailable()).isFalse();
            assertThat(result.bankTransferError()).isEqualTo("E-00014");
        } finally {
            MDC.remove("correlationId");
        }

        verify(sink, times(1)).write(eq(LogLevel.WARN), argThat(line ->
            line.contains("eventId=" + MonitoredEvent.BANK_CALENDAR_MISSING)
                && line.contains("correlationId=request-123")
                && line.contains("functionId=S-22-006")
                && line.contains("result=result=E-00014")));
    }

    @Test
    @Tag("S-26-006/D-15001/18")
    void closedTransferSelectionDoesNotCheckCalendarOrNotify() {
        LogSink sink = mock(LogSink.class);
        AppLogger logger = new AppLogger(sink, Clock.fixed(Instant.EPOCH, ZoneId.of("UTC")));
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T03:00:00Z"), ZoneId.of("Asia/Tokyo"));
        BankCalendar calendar = new BankCalendar(date -> {
            throw new AssertionError("selection-closed dates must not consult the bank calendar");
        });
        ReservationEntryView view = new ReservationEntryView(
            mock(ReservationEntryStore.class), PARAMETERS, calendar, clock, logger);

        ReservationEntryResult.Started result = view.started(1, clock.instant().plusSeconds(600),
            member(), ParticipantType.ADULT, departure(LocalDate.of(2026, 12, 20)), PARTY,
            ReservationPrice.calculate(30000, 20000, PARTY));

        assertThat(result.bankTransferAvailable()).isFalse();
        assertThat(result.bankTransferError()).isEqualTo("E-00011");
        assertThat(result.paymentDeadline()).isNull();
        verifyNoInteractions(sink);
    }

    private static ReservationEntryStore.Member member() {
        return new ReservationEntryStore.Member(1, "山田", "太郎", "ヤマダ", "タロウ",
            LocalDate.of(1990, 1, 1), Gender.MALE, "09012345678", "a@example.com", true);
    }

    private static ReservationEntryStore.Departure departure(LocalDate date) {
        return new ReservationEntryStore.Departure(2, "旅行", date, 30000, 20000, 4,
            DepartureStatus.RECRUITING, TourType.OVERNIGHT);
    }
}
