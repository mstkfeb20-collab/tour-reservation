package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.time.BankCalendar;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22006")
class BankCalendarTest {

    @Test
    @DisplayName("土日と登録された休業日を除き前後の営業日を求める")
    void movesAcrossWeekendsAndHolidays() {
        LocalDate friday = LocalDate.of(2026, 5, 1);
        LocalDate monday = LocalDate.of(2026, 5, 4);
        BankCalendar calendar = new BankCalendar(Set.of(monday)::contains);
        assertThat(calendar.isBusinessDay(friday)).isTrue();
        assertThat(calendar.isBusinessDay(friday.plusDays(1))).isFalse();
        assertThat(calendar.isBusinessDay(friday.plusDays(2))).isFalse();
        assertThat(calendar.isBusinessDay(monday)).isFalse();
        assertThat(calendar.previousOrSame(monday)).isEqualTo(friday);
        assertThat(calendar.previousOrSame(friday)).isEqualTo(friday);
        assertThat(calendar.next(friday)).isEqualTo(monday.plusDays(1));
        assertThat(calendar.next(monday.plusDays(1))).isEqualTo(monday.plusDays(2));
    }

    @Test
    @DisplayName("出発日基準の日前は暦日で求める")
    void countsCalendarDaysFromDeparture() {
        assertThat(BankCalendar.daysBefore(LocalDate.of(2026, 3, 1), 1))
            .isEqualTo(LocalDate.of(2026, 2, 28));
        assertThat(BankCalendar.daysBefore(LocalDate.of(2026, 3, 1), 0))
            .isEqualTo(LocalDate.of(2026, 3, 1));
    }
}
