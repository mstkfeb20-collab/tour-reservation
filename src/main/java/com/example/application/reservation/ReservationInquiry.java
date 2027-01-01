package com.example.application.reservation;

import com.example.domain.money.CancellationAmounts;
import com.example.domain.reservation.CancellationRates;
import com.example.domain.reservation.ReservationInquiryStore;
import com.example.domain.reservation.ReservationInquiryStore.Detail;
import com.example.domain.reservation.ReservationInquiryStore.Summary;
import com.example.domain.reservation.TaxAmounts;
import com.example.domain.reservation.TaxRates;
import com.example.domain.time.BusinessTime;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

public final class ReservationInquiry {
    private final ReservationInquiryStore store;
    private final CancellationRates rates;
    private final TaxRates taxRates;
    private final Clock clock;
    private final int pageSize;

    public ReservationInquiry(ReservationInquiryStore store, CancellationRates rates, TaxRates taxRates,
                              Clock clock, int pageSize) {
        if (pageSize < 1 || pageSize == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("ページ件数が不正です");
        }
        this.store = store;
        this.rates = rates;
        this.taxRates = taxRates;
        this.clock = clock;
        this.pageSize = pageSize;
    }

    public Page list(long memberId, int page) {
        int currentPage = Math.max(0, page);
        LocalDate today = BusinessTime.today(clock);
        List<Summary> rows = store.list(memberId, today, (long) currentPage * pageSize, pageSize + 1);
        List<Summary> visible = rows.subList(0, Math.min(rows.size(), pageSize));
        return new Page(visible.stream().filter(row -> !row.past(today)).toList(),
            visible.stream().filter(row -> row.past(today)).toList(), currentPage, rows.size() > pageSize);
    }

    public Optional<DetailView> detail(long memberId, long reservationId) {
        LocalDate today = BusinessTime.today(clock);
        return store.find(memberId, reservationId).map(detail -> {
            Summary reservation = detail.reservation();
            Estimate estimate = null;
            if (reservation.cancellable(today)) {
                long days = ChronoUnit.DAYS.between(today, reservation.departureDate());
                long fee = CancellationAmounts.fee(reservation.totalPrice(),
                    rates.forDaysBeforeDeparture(reservation.tourType(), days));
                estimate = new Estimate(fee, CancellationAmounts.refund(reservation.paidAmount(), fee));
            }
            var rate = taxRates.forDeparture(reservation.departureDate());
            return new DetailView(detail, reservation.showTransfer(), estimate, detail.amounts().atRate(detail.taxRate(),
                rate), rate.movePointRight(2).stripTrailingZeros().toPlainString());
        });
    }

    public record Page(List<Summary> upcoming, List<Summary> past, int page, boolean hasNext) {
    }

    public record Estimate(long fee, long refund) {
    }

    public record DetailView(Detail detail, boolean showTransfer, Estimate estimate, TaxAmounts amounts,
                             String taxPercent) {
    }
}
