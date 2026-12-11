package com.example.domain.reservation;

import com.example.domain.code.TourType;
import java.math.BigDecimal;
import java.util.Objects;

/** 宿泊あり・日帰りの取消料率（S-17-001/D-04010）。 */
public final class CancellationRates {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal TWENTY_PERCENT = new BigDecimal("0.20");
    private static final BigDecimal THIRTY_PERCENT = new BigDecimal("0.30");
    private static final BigDecimal FORTY_PERCENT = new BigDecimal("0.40");
    private static final BigDecimal FIFTY_PERCENT = new BigDecimal("0.50");
    private static final BigDecimal FULL = BigDecimal.ONE;

    private CancellationRates() {
    }

    public static BigDecimal forDaysBeforeDeparture(TourType tourType, long daysBeforeDeparture) {
        Objects.requireNonNull(tourType);
        if (daysBeforeDeparture < 0) {
            return FULL;
        }
        if (daysBeforeDeparture == 0) {
            return FIFTY_PERCENT;
        }
        if (daysBeforeDeparture == 1) {
            return FORTY_PERCENT;
        }
        if (daysBeforeDeparture <= 7) {
            return THIRTY_PERCENT;
        }
        long noFeeDays = tourType == TourType.OVERNIGHT ? 21 : 11;
        if (daysBeforeDeparture < noFeeDays) {
            return TWENTY_PERCENT;
        }
        return ZERO;
    }
}
