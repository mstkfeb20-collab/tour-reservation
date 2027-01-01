package com.example.domain.payment;

import com.example.domain.code.MatchResult;
import com.example.domain.code.PaymentStatus;
import com.example.domain.code.RefundReason;

public record BankTransferPaymentDecision(
    MatchResult matchResult,
    long paidAmount,
    PaymentStatus paymentStatus,
    long refundAmount,
    RefundReason refundReason) {

    public BankTransferPaymentDecision {
        if (matchResult == null || paymentStatus == null || paidAmount < 0 || refundAmount < 0
            || (refundAmount == 0) != (refundReason == null)) {
            throw new IllegalArgumentException("振込入金の判定結果が不正です");
        }
    }
}
