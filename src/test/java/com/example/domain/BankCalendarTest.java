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

    @Test
    @Tag("S-26-006/D-15001/24")
    @Tag("S-26-006/D-15001/25")
    @DisplayName("年の1月1日の休業日行で暦の投入有無を判定する")
    void detectsCalendarYearAvailabilityByJanuaryFirst() {
        BankCalendar missing = new BankCalendar(date -> false);
        BankCalendar available = new BankCalendar(date -> date.equals(LocalDate.of(2027, 1, 1)));

        assertThat(missing.isCalendarAvailable(LocalDate.of(2027, 6, 1))).isFalse();
        assertThat(available.isCalendarAvailable(LocalDate.of(2027, 6, 1))).isTrue();
    }
}
