package com.example.application.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.domain.code.DepartureStatus;
import com.example.domain.code.PaymentMethod;
import com.example.domain.code.PaymentStatus;
import com.example.domain.code.ReservationStatus;
import com.example.domain.code.TourType;
import com.example.domain.reservation.CancellationRates;
import com.example.domain.reservation.ReservationInquiryStore;
import com.example.domain.reservation.TaxAmounts;
import com.example.domain.reservation.TaxRates;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22007")
class ReservationInquiryTest {
    private static final LocalDate DEPARTURE = LocalDate.of(2027, 5, 10);
    private static final CancellationRates RATES = new CancellationRates(21, 11, 8, 2, 1, 0,
        "前日", BigDecimal.ZERO, new BigDecimal("0.2"), new BigDecimal("0.3"),
        new BigDecimal("0.4"), new BigDecimal("0.5"), BigDecimal.ONE);

    @Test
    @Tag("REQ-21012")
    @Tag("S-26-007/D-15001/1")
    @Tag("S-26-007/D-15003/3")
    @DisplayName("出発前日23時59分は取消料と返金額を表示し当日0時に非表示とする")
    void estimateStopsAtMidnightJst() {
        ReservationInquiryStore store = mock(ReservationInquiryStore.class);
        var reservation = reservation(ReservationStatus.RESERVED, PaymentMethod.BANK_TRANSFER, PaymentStatus.UNPAID);
        when(store.find(7, 12)).thenReturn(Optional.of(new ReservationInquiryStore.Detail(reservation,
            "電話", "メール", DEPARTURE.minusDays(3), "1234567", List.of(),
            new TaxAmounts(10000, 10000, 0), BigDecimal.ZERO)));

        var before = inquiry(store, "2027-05-09T14:59:00Z").detail(7, 12).orElseThrow();
        assertThat(before.estimate().fee()).isEqualTo(4000);
        assertThat(before.estimate().refund()).isEqualTo(1000);
        assertThat(before.showTransfer()).isTrue();
        assertThat(inquiry(store, "2027-05-09T15:00:00Z").detail(7, 12).orElseThrow().estimate()).isNull();
    }

    @Test
    @Tag("REQ-21011")
    @Tag("S-26-007/D-15001/2")
    @Tag("S-26-007/D-15003/3")
    @DisplayName("取消済と出発日経過を過去に分け当日はこれからの予約に含める")
    void separatesPastReservations() {
        ReservationInquiryStore store = mock(ReservationInquiryStore.class);
        var today = reservation(ReservationStatus.RESERVED, PaymentMethod.CARD, PaymentStatus.PAID);
        var cancelled = reservation(ReservationStatus.RESERVATION_CANCELLED, PaymentMethod.CARD, PaymentStatus.PAID);
        when(store.list(7, DEPARTURE, 0, 21)).thenReturn(List.of(today, cancelled));
        when(store.list(7, DEPARTURE.plusDays(1), 0, 21)).thenReturn(List.of(today, cancelled));
        var page = inquiry(store, "2027-05-10T00:00:00Z").list(7, 0);
        assertThat(page.upcoming()).containsExactly(today);
        assertThat(page.past()).containsExactly(cancelled);
        assertThat(inquiry(store, "2027-05-10T15:00:00Z").list(7, 0).past()).containsExactly(today, cancelled);
    }

    @Test
    @Tag("REQ-21012")
    @Tag("S-26-007/D-15001/2")
    @DisplayName("予約IDと認証会員IDの両方で検索し存在しない予約も参照できない")
    void scopesDetailToMember() {
        ReservationInquiryStore store = mock(ReservationInquiryStore.class);
        assertThat(inquiry(store, "2027-05-09T14:59:00Z").detail(8, 12)).isEmpty();
        verify(store).find(8, 12);
    }

    @Test
    @Tag("REQ-21011")
    @Tag("S-26-007/D-15003/2")
    @DisplayName("20件を表示して21件目から次ページがあることを判定する")
    void pageBoundary() {
        ReservationInquiryStore store = mock(ReservationInquiryStore.class);
        var row = reservation(ReservationStatus.RESERVED, PaymentMethod.CARD, PaymentStatus.PAID);
        when(store.list(7, DEPARTURE.minusDays(1), 0, 21)).thenReturn(java.util.Collections.nCopies(21, row));
        var page = inquiry(store, "2027-05-09T14:59:00Z").list(7, 0);
        assertThat(page.upcoming()).hasSize(20);
        assertThat(page.hasNext()).isTrue();
    }

    private static ReservationInquiry inquiry(ReservationInquiryStore store, String instant) {
        var taxRates = new TaxRates(List.of(new TaxRates.Rate(DEPARTURE.minusYears(1), BigDecimal.ZERO)),
            DEPARTURE.minusYears(1));
        return new ReservationInquiry(store, RATES, taxRates, Clock.fixed(Instant.parse(instant), ZoneOffset.UTC), 20);
    }

    private static ReservationInquiryStore.Summary reservation(ReservationStatus status, PaymentMethod method,
                                                                 PaymentStatus payment) {
        return new ReservationInquiryStore.Summary(12, "ABCDEFGH2345", "旅行", DEPARTURE, TourType.OVERNIGHT,
            1, 0, 0, 10000, status, method, payment, 5000, DepartureStatus.CONFIRMED);
    }
}
