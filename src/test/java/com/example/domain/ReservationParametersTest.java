package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.domain.reservation.BankTransferTerms;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.time.BankCalendar;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22006")
class ReservationParametersTest {

    private final ReservationParameters parameters = new ReservationParameters(10, 21, 7, 15, 14, 12, 3, 9);

    @Test
    @Tag("S-26-006/D-15003/2")
    @DisplayName("予約受付・振込選択・催行判定の期限は出発日基準の暦日")
    void calculatesDepartureBasedCutoffs() {
        LocalDate departure = LocalDate.of(2026, 6, 30);

        assertThat(parameters.bookingCutoff(departure)).isEqualTo(LocalDate.of(2026, 6, 20));
        assertThat(parameters.bankTransferCutoff(departure)).isEqualTo(LocalDate.of(2026, 6, 9));
        assertThat(parameters.departureDecisionDate(departure)).isEqualTo(LocalDate.of(2026, 6, 16));
    }

    @Test
    @Tag("S-26-006/D-15003/3")
    @DisplayName("支払期限は予約日+7日と出発日-15日の早い日")
    void calculatesEarlierOrdinaryDeadline() {
        LocalDate departure = LocalDate.of(2026, 6, 30);

        assertThat(parameters.paymentDeadline(LocalDate.of(2026, 6, 1), departure,
            new BankCalendar(date -> false))).isEqualTo(LocalDate.of(2026, 6, 8));
        BankCalendar calendar = new BankCalendar(date -> false);
        LocalDate deadline = parameters.paymentDeadline(LocalDate.of(2026, 6, 10), departure, calendar);

        assertThat(deadline).isEqualTo(LocalDate.of(2026, 6, 15));
        assertThat(calendar.next(deadline)).isEqualTo(parameters.departureDecisionDate(departure));
    }

    @Test
    @Tag("S-26-006/D-15003/3")
    @DisplayName("振込選択は出発日の21日前まで受け付ける")
    void transferAvailabilityIncludesTwentyFirstDayBeforeDeparture() {
        Clock clock = Clock.fixed(Instant.parse("2026-06-01T03:00:00Z"), ZoneOffset.UTC);
        BankCalendar calendar = new BankCalendar(date -> false);

        assertThat(parameters.bankTransferTerms(clock, LocalDate.of(2026, 6, 22), calendar).available()).isTrue();
        assertThat(parameters.bankTransferTerms(clock, LocalDate.of(2026, 6, 23), calendar).available()).isTrue();
        assertThat(parameters.bankTransferTerms(clock, LocalDate.of(2026, 6, 21), calendar).available()).isFalse();
    }

    @Test
    @Tag("S-26-006/D-15003/4")
    @DisplayName("通常の支払期限が銀行休業日なら前の営業日にする")
    void movesHolidayDeadlineToPreviousBusinessDay() {
        LocalDate departure = LocalDate.of(2026, 6, 30);
        BankCalendar calendar = new BankCalendar(date -> false);

        assertThat(parameters.paymentDeadline(LocalDate.of(2026, 6, 6), departure, calendar))
            .isEqualTo(LocalDate.of(2026, 6, 12));
    }

    @Test
    @Tag("S-26-006/D-15003/4")
    @DisplayName("休業日とJ110からJ130までの連休を考慮して支払期限を繰り上げる")
    void advancesDeadlineForBankHolidaysAndDecisionDay() {
        LocalDate departure = LocalDate.of(2026, 6, 30);
        BankCalendar calendar = new BankCalendar(Set.of(
            LocalDate.of(2026, 6, 15),
            LocalDate.of(2026, 6, 16),
            LocalDate.of(2026, 6, 17))::contains);

        LocalDate deadline = parameters.paymentDeadline(LocalDate.of(2026, 6, 8), departure, calendar);

        assertThat(deadline).isEqualTo(LocalDate.of(2026, 6, 11));
        assertThat(calendar.next(deadline)).isEqualTo(LocalDate.of(2026, 6, 12));
        assertThat(calendar.next(deadline)).isBefore(parameters.departureDecisionDate(departure));
    }

    @Test
    @Tag("S-26-006/D-15003/4")
    @DisplayName("催行判定日が休業日なら、その直前のJ110で取り込める日まで繰り上げる")
    void advancesBeforeNonBusinessDecisionDate() {
        LocalDate departure = LocalDate.of(2026, 6, 27);
        BankCalendar calendar = new BankCalendar(date -> false);

        LocalDate deadline = parameters.paymentDeadline(LocalDate.of(2026, 6, 5), departure, calendar);

        assertThat(parameters.departureDecisionDate(departure)).isEqualTo(LocalDate.of(2026, 6, 13));
        assertThat(deadline).isEqualTo(LocalDate.of(2026, 6, 11));
        assertThat(calendar.next(deadline)).isBefore(parameters.departureDecisionDate(departure));
    }

    @Test
    @Tag("S-26-006/D-15003/7")
    @DisplayName("年末年始の休業日で期限が予約日当日なら振込可、前日なら不可")
    void transferAvailabilityHandlesYearEndHolidayBoundary() {
        LocalDate departure = LocalDate.of(2027, 1, 18);
        BankCalendar calendar = new BankCalendar(Set.of(
            LocalDate.of(2026, 12, 28),
            LocalDate.of(2026, 12, 29),
            LocalDate.of(2026, 12, 30),
            LocalDate.of(2026, 12, 31),
            LocalDate.of(2027, 1, 1),
            LocalDate.of(2027, 1, 4))::contains);

        BankTransferTerms deadlineToday = parameters.bankTransferTerms(
            Clock.fixed(Instant.parse("2026-12-24T03:00:00Z"), ZoneOffset.UTC), departure, calendar);
        BankTransferTerms deadlinePreviousDay = parameters.bankTransferTerms(
            Clock.fixed(Instant.parse("2026-12-24T15:00:00Z"), ZoneOffset.UTC), departure, calendar);

        assertThat(parameters.departureDecisionDate(departure)).isEqualTo(LocalDate.of(2027, 1, 4));
        assertThat(calendar.isBusinessDay(parameters.departureDecisionDate(departure))).isFalse();
        assertThat(deadlineToday.paymentDeadline()).isEqualTo(LocalDate.of(2026, 12, 24));
        assertThat(deadlineToday.available()).isTrue();
        assertThat(calendar.next(deadlineToday.paymentDeadline())).isEqualTo(LocalDate.of(2026, 12, 25));
        assertThat(deadlinePreviousDay.paymentDeadline()).isEqualTo(LocalDate.of(2026, 12, 24));
        assertThat(deadlinePreviousDay.available()).isFalse();
    }

    @Test
    @Tag("S-26-006/D-15001/18")
    @DisplayName("暦のない催行判定年を期限候補がまたぐ場合は振込不可にする")
    void detectsMissingCalendarInIntermediateDeadlineYear() {
        LocalDate reservationDate = LocalDate.of(2027, 12, 26);
        LocalDate departureDate = LocalDate.of(2028, 1, 17);
        BankCalendar calendar = new BankCalendar(date -> date.equals(LocalDate.of(2027, 1, 1)));

        assertThat(parameters.paymentDeadline(reservationDate, departureDate, calendar))
            .isEqualTo(LocalDate.of(2027, 12, 31));
        assertThat(parameters.calendarMissing(reservationDate, departureDate, calendar)).isTrue();
    }

    @Test
    @Tag("S-26-006/D-15001/14")
    @DisplayName("振込確定時の日付をオンラインClockのJST日付で判定する")
    void usesJstClockDateForTransferAvailability() {
        LocalDate departure = LocalDate.of(2027, 1, 20);
        BankCalendar calendar = new BankCalendar(date -> false);

        BankTransferTerms beforeCutoff = parameters.bankTransferTerms(
            Clock.fixed(Instant.parse("2026-12-30T14:59:00Z"), ZoneOffset.UTC), departure, calendar);
        BankTransferTerms afterCutoff = parameters.bankTransferTerms(
            Clock.fixed(Instant.parse("2026-12-30T15:01:00Z"), ZoneOffset.UTC), departure, calendar);

        assertThat(beforeCutoff.available()).isTrue();
        assertThat(afterCutoff.available()).isFalse();
    }

    @Test
    @DisplayName("期限パラメータに0以下の日数を設定できない")
    void rejectsNonPositiveDayCounts() {
        assertThatThrownBy(() -> new ReservationParameters(0, 21, 7, 15, 14, 12, 3, 9))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReservationParameters(10, 0, 7, 15, 14, 12, 3, 9))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReservationParameters(10, 21, 0, 15, 14, 12, 3, 9))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReservationParameters(10, 21, 7, 0, 14, 12, 3, 9))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReservationParameters(10, 21, 7, 15, -1, 12, 3, 9))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReservationParameters(10, 21, 7, 15, 14, 3, 3, 9))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReservationParameters(10, 21, 7, 15, 14, 12, -1, 9))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReservationParameters(10, 21, 7, 15, 14, 12, 3, 0))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
