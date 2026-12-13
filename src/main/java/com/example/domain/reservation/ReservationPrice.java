package com.example.domain.reservation;

/** 大人・子供料金の合計（S-22-006/D-04001/1）。 */
public record ReservationPrice(int yen) {

    public ReservationPrice {
        if (yen < 0) {
            throw new IllegalArgumentException("旅行代金は0円以上で指定してください");
        }
    }

    public static ReservationPrice calculate(int adultPrice, int childPrice, ReservationParty party) {
        if (adultPrice < 0 || childPrice < 0 || party == null) {
            throw new IllegalArgumentException("料金または予約人数が正しくありません");
        }
        try {
            return new ReservationPrice(Math.addExact(
                Math.multiplyExact(adultPrice, party.adults()),
                Math.multiplyExact(childPrice, party.children())));
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("旅行代金が上限を超えています", e);
        }
    }
}
