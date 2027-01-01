package com.example.domain.reservation;

import java.math.BigDecimal;

/** 確認画面で提示した料金。受付トークンに結び付けて保存する。 */
public record ReservationQuote(long holdId, long departureId, ReservationParty party,
                               int adultPrice, int childPrice, BigDecimal rate, TaxAmounts amounts) {
    public ReservationQuote {
        if (holdId < 1 || departureId < 1 || party == null || rate == null || amounts == null
            || !amounts.equals(TaxAmounts.booking(adultPrice, childPrice, party, rate))) {
            throw new IllegalArgumentException("確認した旅行代金が正しくありません");
        }
    }

    public static ReservationQuote calculate(long holdId, long departureId, ReservationParty party,
                                             int adultPrice, int childPrice, BigDecimal rate) {
        return new ReservationQuote(holdId, departureId, party, adultPrice, childPrice, rate,
            TaxAmounts.booking(adultPrice, childPrice, party, rate));
    }

    public String percent() {
        return rate.movePointRight(2).stripTrailingZeros().toPlainString();
    }
}
