package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.code.DepartureStatus;
import com.example.domain.tour.DepartureInfo;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-21006")
@DisplayName("出発日の予約受付状態")
class DepartureStatusTest {

    private final LocalDate today = LocalDate.of(2026, 12, 12);

    @Test
    @Tag("S-26-005/D-15003/3")
    @Tag("S-26-005/D-15003/4")
    @DisplayName("11日前・10日前は募集中と催行確定を受付中とし9日前と催行中止は受付終了にする")
    void displaysBookingCutoffAndCancellation() {
        assertThat(label(DepartureStatus.RECRUITING, 11)).isEqualTo("受付中");
        assertThat(label(DepartureStatus.RECRUITING, 10)).isEqualTo("受付中");
        assertThat(label(DepartureStatus.RECRUITING, 9)).isEqualTo("受付終了");
        assertThat(label(DepartureStatus.CONFIRMED, 11)).isEqualTo("催行確定");
        assertThat(label(DepartureStatus.CONFIRMED, 10)).isEqualTo("催行確定");
        assertThat(label(DepartureStatus.CONFIRMED, 9)).isEqualTo("受付終了");
        assertThat(label(DepartureStatus.DEPARTURE_CANCELLED, 11)).isEqualTo("受付終了");
    }

    @Test
    @Tag("S-26-005/D-15003/4")
    @DisplayName("予約は募集中・催行確定の10日前までで残席と人数条件を満たすときだけ可能にする")
    void onlyAcceptsEligiblePartiesAndDepartures() {
        assertThat(info(11, 3, DepartureStatus.RECRUITING).acceptsReservations(today, 10, 2, 1, 1, 9)).isTrue();
        assertThat(info(10, 3, DepartureStatus.CONFIRMED).acceptsReservations(today, 10, 2, 1, 0, 9)).isTrue();
        assertThat(info(9, 3, DepartureStatus.RECRUITING).acceptsReservations(today, 10, 2, 1, 0, 9)).isFalse();
        assertThat(info(11, 3, DepartureStatus.DEPARTURE_CANCELLED).acceptsReservations(today, 10, 2, 1, 0, 9))
            .isFalse();
        assertThat(info(11, 2, DepartureStatus.RECRUITING).acceptsReservations(today, 10, 2, 1, 0, 9)).isFalse();
        assertThat(info(11, 20, DepartureStatus.RECRUITING).acceptsReservations(today, 10, 0, 1, 0, 9)).isFalse();
        assertThat(info(11, 20, DepartureStatus.RECRUITING).acceptsReservations(today, 10, 2, 8, 0, 9)).isFalse();
        assertThat(info(11, 20, DepartureStatus.RECRUITING).acceptsReservations(today, 10, 2, 0, 3, 9)).isFalse();
        assertThat(info(11, 20, DepartureStatus.RECRUITING).acceptsReservations(today, 10, 2, 2, 0, 3)).isFalse();
    }

    private String label(DepartureStatus status, int daysAway) {
        return status.displayLabel(today.plusDays(daysAway), today, 10);
    }

    private DepartureInfo info(int daysAway, int seats, DepartureStatus status) {
        return new DepartureInfo(1, today.plusDays(daysAway), 1000, 800, seats, status);
    }
}
