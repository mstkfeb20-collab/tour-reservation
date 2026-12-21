package com.example.domain.reservation;

import com.example.domain.time.BankCalendar;
import com.example.domain.time.BusinessTime;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Objects;

/** 予約・振込期限の共通パラメータ（S-17-001/D-04010）。 */
public record ReservationParameters(
    int bookingDaysBeforeDeparture,
    int bankTransferDaysBeforeDeparture,
    int paymentDueDaysAfterReservation,
    int paymentDueDaysBeforeDeparture,
    int departureDecisionDaysBeforeDeparture,
    int adultMinAge,
    int childMinAge,
    int maxPartySize) {

    public ReservationParameters {
        if (bookingDaysBeforeDeparture < 1 || bankTransferDaysBeforeDeparture < 1
            || paymentDueDaysAfterReservation < 1 || paymentDueDaysBeforeDeparture < 1
            || departureDecisionDaysBeforeDeparture < 1 || adultMinAge <= childMinAge || childMinAge < 0
            || maxPartySize < 1) {
            throw new IllegalArgumentException("予約・支払期限の日数は1以上で指定してください");
        }
    }

    public LocalDate bookingCutoff(LocalDate departureDate) {
        return daysBefore(departureDate, bookingDaysBeforeDeparture);
    }

    public LocalDate bankTransferCutoff(LocalDate departureDate) {
        return daysBefore(departureDate, bankTransferDaysBeforeDeparture);
    }

    public LocalDate departureDecisionDate(LocalDate departureDate) {
        return daysBefore(departureDate, departureDecisionDaysBeforeDeparture);
    }

    public LocalDate paymentDeadline(LocalDate reservationDate, LocalDate departureDate, BankCalendar calendar) {
        Objects.requireNonNull(reservationDate);
        Objects.requireNonNull(departureDate);
        Objects.requireNonNull(calendar);

        LocalDate ordinaryDeadline = reservationDate.plusDays(paymentDueDaysAfterReservation);
        LocalDate departureDeadline = daysBefore(departureDate, paymentDueDaysBeforeDeparture);
        LocalDate lastJ110Date = calendar.previousOrSame(departureDecisionDate(departureDate));
        LocalDate latestReceiptDate = lastJ110Date.minusDays(1);
        LocalDate deadline = ordinaryDeadline.isBefore(departureDeadline) ? ordinaryDeadline : departureDeadline;
        if (latestReceiptDate.isBefore(deadline)) {
            deadline = latestReceiptDate;
        }
        return calendar.previousOrSame(deadline);
    }

    public BankTransferTerms bankTransferTerms(Clock clock, LocalDate departureDate, BankCalendar calendar) {
        LocalDate reservationDate = BusinessTime.today(Objects.requireNonNull(clock));
        LocalDate deadline = paymentDeadline(reservationDate, departureDate, calendar);
        boolean withinSelectionPeriod = !reservationDate.isAfter(bankTransferCutoff(departureDate));
        return new BankTransferTerms(deadline, withinSelectionPeriod && !deadline.isBefore(reservationDate));
    }

    public boolean calendarMissing(LocalDate reservationDate, LocalDate departureDate, BankCalendar calendar) {
        Objects.requireNonNull(reservationDate);
        Objects.requireNonNull(departureDate);
        Objects.requireNonNull(calendar);
        LocalDate ordinaryDeadline = reservationDate.plusDays(paymentDueDaysAfterReservation);
        LocalDate departureDeadline = daysBefore(departureDate, paymentDueDaysBeforeDeparture);
        if (!calendar.isCalendarAvailable(ordinaryDeadline)
            || !calendar.isCalendarAvailable(departureDeadline)
            || !calendarAvailableForPreviousOrSame(departureDecisionDate(departureDate), calendar)) {
            return true;
        }

        LocalDate lastJ110Date = calendar.previousOrSame(departureDecisionDate(departureDate));
        LocalDate latestReceiptDate = lastJ110Date.minusDays(1);
        LocalDate deadline = ordinaryDeadline.isBefore(departureDeadline) ? ordinaryDeadline : departureDeadline;
        if (latestReceiptDate.isBefore(deadline)) {
            deadline = latestReceiptDate;
        }
        return !calendarAvailableForPreviousOrSame(deadline, calendar);
    }

    private static boolean calendarAvailableForPreviousOrSame(LocalDate date, BankCalendar calendar) {
        int checkedYear = Integer.MIN_VALUE;
        LocalDate candidate = date;
        while (true) {
            if (candidate.getYear() != checkedYear) {
                if (!calendar.isCalendarAvailable(candidate)) {
                    return false;
                }
                checkedYear = candidate.getYear();
            }
            if (calendar.isBusinessDay(candidate)) {
                return true;
            }
            candidate = candidate.minusDays(1);
        }
    }

    private static LocalDate daysBefore(LocalDate date, int days) {
        return BankCalendar.daysBefore(Objects.requireNonNull(date), days);
    }
}
