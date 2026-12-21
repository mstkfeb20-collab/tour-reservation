package com.example.domain.reservation;

import com.example.domain.code.TourType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** 宿泊あり・日帰りの取消料率（S-17-001/D-04010）。 */
public record CancellationRates(
    int overnightNoFeeDays,
    int dayTripNoFeeDays,
    int twentyPercentFromDays,
    int thirtyPercentFromDays,
    int fortyPercentFromDays,
    int fiftyPercentFromDays,
    String fortyPercentDayLabel,
    BigDecimal zero,
    BigDecimal twentyPercent,
    BigDecimal thirtyPercent,
    BigDecimal fortyPercent,
    BigDecimal fiftyPercent,
    BigDecimal full) {

    public CancellationRates {
        if (overnightNoFeeDays < twentyPercentFromDays
            || dayTripNoFeeDays < twentyPercentFromDays
            || twentyPercentFromDays <= thirtyPercentFromDays
            || thirtyPercentFromDays <= fortyPercentFromDays
            || fortyPercentFromDays <= fiftyPercentFromDays
            || fiftyPercentFromDays < 0
            || fortyPercentDayLabel == null || fortyPercentDayLabel.isBlank()
            || zero == null || twentyPercent == null || thirtyPercent == null || fortyPercent == null
            || fiftyPercent == null || full == null) {
            throw new IllegalArgumentException("取消料の設定が正しくありません");
        }
    }

    public BigDecimal forDaysBeforeDeparture(TourType tourType, long daysBeforeDeparture) {
        Objects.requireNonNull(tourType);
        if (daysBeforeDeparture < 0) {
            return full;
        }
        if (daysBeforeDeparture <= fiftyPercentFromDays) {
            return fiftyPercent;
        }
        if (daysBeforeDeparture <= fortyPercentFromDays) {
            return fortyPercent;
        }
        if (daysBeforeDeparture < twentyPercentFromDays) {
            return thirtyPercent;
        }
        int noFeeDays = tourType == TourType.OVERNIGHT ? overnightNoFeeDays : dayTripNoFeeDays;
        return daysBeforeDeparture < noFeeDays ? twentyPercent : zero;
    }

    public List<String> terms(TourType tourType) {
        int noFeeDays = tourType == TourType.OVERNIGHT ? overnightNoFeeDays : dayTripNoFeeDays;
        return List.of(
            "出発日の" + noFeeDays + "日前まで："
                + (zero.signum() == 0 ? "無料" : "旅行代金の" + percentage(zero) + "%"),
            "出発日の" + (noFeeDays - 1) + "〜" + twentyPercentFromDays + "日前：旅行代金の"
                + percentage(twentyPercent) + "%",
            "出発日の" + (twentyPercentFromDays - 1) + "〜" + thirtyPercentFromDays
                + "日前：旅行代金の" + percentage(thirtyPercent) + "%",
            "出発日の" + fortyPercentDayLabel + "：旅行代金の" + percentage(fortyPercent) + "%",
            "出発日当日の規定の出発時刻より前：旅行代金の" + percentage(fiftyPercent) + "%",
            "規定の出発時刻以降・無連絡の不参加：旅行代金の" + percentage(full) + "%");
    }

    private static String percentage(BigDecimal rate) {
        return rate.movePointRight(2).stripTrailingZeros().toPlainString();
    }
}
