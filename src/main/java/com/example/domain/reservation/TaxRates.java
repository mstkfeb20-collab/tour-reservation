package com.example.domain.reservation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;

/** 適用開始日による税率表（S-17-001/D-04010/39・/40）。 */
public final class TaxRates {
    private final NavigableMap<LocalDate, BigDecimal> rates;

    public TaxRates(List<Rate> entries, LocalDate firstAcceptedDate) {
        if (entries == null || entries.isEmpty() || firstAcceptedDate == null) {
            throw new IllegalArgumentException("税率表が正しくありません");
        }
        var sorted = new TreeMap<LocalDate, BigDecimal>();
        for (Rate entry : entries) {
            if (entry == null || entry.startDate() == null || entry.rate() == null || entry.rate().signum() < 0
                || sorted.putIfAbsent(entry.startDate(), entry.rate()) != null) {
                throw new IllegalArgumentException("税率表が正しくありません");
            }
        }
        if (sorted.firstKey().isAfter(firstAcceptedDate)) {
            throw new IllegalArgumentException("受付日に適用できる税率がありません");
        }
        this.rates = java.util.Collections.unmodifiableNavigableMap(sorted);
    }

    public BigDecimal forDeparture(LocalDate departure) {
        var entry = rates.floorEntry(departure);
        if (entry == null) {
            throw new IllegalArgumentException("出発日に適用できる税率がありません");
        }
        return entry.getValue();
    }

    public List<Rate> entries() {
        return rates.descendingMap().entrySet().stream()
            .map(entry -> new Rate(entry.getKey(), entry.getValue())).toList();
    }

    public record Rate(LocalDate startDate, BigDecimal rate) {
    }
}
