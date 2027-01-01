package com.example.domain.reservation;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

/** 税込の旅行代金とその内訳（S-17-001/D-04002）。 */
public record TaxAmounts(int inclusive, int exclusive, int tax) {

    public TaxAmounts {
        if (inclusive < 0 || exclusive < 0 || tax < 0 || (long) exclusive + tax != inclusive) {
            throw new IllegalArgumentException("金額の内訳が正しくありません");
        }
    }

    public static int inclusiveUnit(int exclusive, BigDecimal rate) {
        requireRate(rate);
        if (exclusive < 0) {
            throw new IllegalArgumentException("料金が正しくありません");
        }
        try {
            return BigDecimal.valueOf(exclusive).multiply(BigDecimal.ONE.add(rate))
                .setScale(0, RoundingMode.DOWN).intValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("料金が上限を超えています", e);
        }
    }

    public static TaxAmounts booking(int adult, int child, ReservationParty party, BigDecimal rate) {
        if (party == null || adult < 0 || child < 0) {
            throw new IllegalArgumentException("料金または予約人数が正しくありません");
        }
        try {
            int total = Math.addExact(Math.multiplyExact(inclusiveUnit(adult, rate), party.adults()),
                Math.multiplyExact(inclusiveUnit(child, rate), party.children()));
            int beforeTax = Math.addExact(Math.multiplyExact(adult, party.adults()),
                Math.multiplyExact(child, party.children()));
            return new TaxAmounts(total, beforeTax, total - beforeTax);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("旅行代金が上限を超えています", e);
        }
    }

    public TaxAmounts atRate(BigDecimal savedRate, BigDecimal currentRate) {
        requireRate(savedRate);
        requireRate(currentRate);
        if (savedRate.compareTo(currentRate) == 0) {
            return this;
        }
        BigInteger numerator = currentRate.unscaledValue();
        BigInteger denominator = BigInteger.ONE;
        if (currentRate.scale() >= 0) {
            denominator = BigInteger.TEN.pow(currentRate.scale());
        } else {
            numerator = numerator.multiply(BigInteger.TEN.pow(-currentRate.scale()));
        }
        int revisedTax = BigInteger.valueOf(inclusive).multiply(numerator)
            .divide(denominator.add(numerator)).intValueExact();
        return new TaxAmounts(inclusive, inclusive - revisedTax, revisedTax);
    }

    private static void requireRate(BigDecimal rate) {
        if (rate == null || rate.signum() < 0) {
            throw new IllegalArgumentException("税率が正しくありません");
        }
    }
}
