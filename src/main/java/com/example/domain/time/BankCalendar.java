package com.example.domain.time;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Objects;
import java.util.function.Predicate;

/** 土日と銀行休業日の暦（S-17-001/D-04006）。 */
public final class BankCalendar {

    private final Predicate<LocalDate> holiday;

    public BankCalendar(Predicate<LocalDate> holiday) {
        this.holiday = Objects.requireNonNull(holiday);
    }

    public boolean isBusinessDay(LocalDate date) {
        DayOfWeek day = date.getDayOfWeek();
        return day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY && !holiday.test(date);
    }

    public boolean isCalendarAvailable(LocalDate date) {
        Objects.requireNonNull(date);
        return holiday.test(LocalDate.of(date.getYear(), 1, 1));
    }

    public LocalDate previousOrSame(LocalDate date) {
        LocalDate result = date;
        while (!isBusinessDay(result)) {
            result = result.minusDays(1);
        }
        return result;
    }

    public LocalDate next(LocalDate date) {
        LocalDate result = date.plusDays(1);
        while (!isBusinessDay(result)) {
            result = result.plusDays(1);
        }
        return result;
    }

    public static LocalDate daysBefore(LocalDate departure, long days) {
        return departure.minusDays(days);
    }
}
