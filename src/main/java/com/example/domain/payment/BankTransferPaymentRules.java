package com.example.domain.payment;

import com.example.domain.code.CancelReason;
import com.example.domain.code.MatchResult;
import com.example.domain.code.PaymentStatus;
import com.example.domain.code.RefundReason;
import com.example.domain.code.ReservationStatus;
import java.time.LocalDate;
import java.util.Objects;

public final class BankTransferPaymentRules {

    private BankTransferPaymentRules() {
    }

    public static BankTransferPaymentDecision decide(
        LocalDate depositDate,
        LocalDate departureDate,
        long depositAmount,
        long previouslyPaid,
        long savedTotalPrice,
        ReservationStatus reservationStatus,
        CancelReason cancelReason,
        PaymentStatus paymentStatus) {
        Objects.requireNonNull(depositDate);
        Objects.requireNonNull(departureDate);
        Objects.requireNonNull(reservationStatus);
        Objects.requireNonNull(paymentStatus);
        if (depositAmount <= 0 || previouslyPaid < 0 || savedTotalPrice < 0
            || (reservationStatus == ReservationStatus.RESERVATION_CANCELLED) != (cancelReason != null)) {
            throw new IllegalArgumentException("振込入金の判定に使う値が不正です");
        }

        if (reservationStatus == ReservationStatus.RESERVATION_CANCELLED) {
            RefundReason reason = switch (cancelReason) {
                case CANCEL_PAYMENT_EXPIRED -> previouslyPaid > 0
                    ? RefundReason.REFUND_PARTIAL_PAYMENT_EXPIRED : RefundReason.REFUND_CANCELLED_DEPOSIT;
                default -> previouslyPaid > 0
                    ? RefundReason.REFUND_PARTIAL_PAYMENT_CANCEL : RefundReason.REFUND_CANCELLED_DEPOSIT;
            };
            return refund(MatchResult.MATCH_CANCELLED_DEPOSIT, previouslyPaid, paymentStatus, depositAmount, reason);
        }
        if (paymentStatus == PaymentStatus.PAID) {
            RefundReason reason = depositDate.isAfter(departureDate)
                ? RefundReason.AFTER_DEPARTURE_DEPOSIT : RefundReason.REFUND_PAID_ACCOUNT_DEPOSIT;
            return refund(MatchResult.MATCH_PAID_ACCOUNT_DEPOSIT, previouslyPaid, paymentStatus, depositAmount, reason);
        }

        long totalPaid = Math.addExact(previouslyPaid, depositAmount);
        if (totalPaid < savedTotalPrice) {
            return new BankTransferPaymentDecision(MatchResult.UNDERPAID, totalPaid, PaymentStatus.UNPAID, 0, null);
        }
        if (totalPaid > savedTotalPrice) {
            return refund(MatchResult.OVERPAID, totalPaid, PaymentStatus.PAID, totalPaid - savedTotalPrice,
                RefundReason.OVERPAYMENT);
        }
        return new BankTransferPaymentDecision(MatchResult.MATCHED, totalPaid, PaymentStatus.PAID, 0, null);
    }

    private static BankTransferPaymentDecision refund(
        MatchResult matchResult, long paidAmount, PaymentStatus paymentStatus, long refundAmount, RefundReason reason) {
        return new BankTransferPaymentDecision(matchResult, paidAmount, paymentStatus, refundAmount, reason);
    }
}
