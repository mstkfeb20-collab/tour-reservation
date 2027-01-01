package com.example.domain.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.domain.code.CancelReason;
import com.example.domain.code.MatchResult;
import com.example.domain.code.PaymentStatus;
import com.example.domain.code.RefundReason;
import com.example.domain.code.ReservationStatus;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22009")
@DisplayName("REQ-22009 振込入金の判定")
class BankTransferPaymentRulesTest {

    private static final LocalDate DEPOSIT_DATE = LocalDate.of(2027, 1, 2);
    private static final LocalDate DEPARTURE_DATE = LocalDate.of(2027, 2, 1);

    @Test
    @Tag("S-22-009/D-04003/8")
    @Tag("S-22-009/D-04004/1")
    @Tag("S-26-009/D-15001/25")
    @DisplayName("保存済み税込旅行代金に達したら入金済にし、税率変更後の額を求めない")
    void reachesTheSavedTotalPrice() {
        BankTransferPaymentDecision result = decide(100, 900, 1000, ReservationStatus.RESERVED, null,
            PaymentStatus.UNPAID);

        assertThat(result.matchResult()).isEqualTo(MatchResult.MATCHED);
        assertThat(result.paidAmount()).isEqualTo(1000);
        assertThat(result.paymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(result.refundAmount()).isZero();
    }

    @Test
    @Tag("S-22-009/D-04003/2")
    @Tag("S-22-009/D-04004/1")
    @Tag("S-26-009/D-15001/2")
    @DisplayName("部分入金は未払いのまま累計し、金額不足として返す")
    void keepsPartialPaymentUnpaid() {
        BankTransferPaymentDecision result = decide(200, 300, 1000, ReservationStatus.RESERVED, null,
            PaymentStatus.UNPAID);

        assertThat(result.matchResult()).isEqualTo(MatchResult.UNDERPAID);
        assertThat(result.paidAmount()).isEqualTo(500);
        assertThat(result.paymentStatus()).isEqualTo(PaymentStatus.UNPAID);
        assertThat(result.refundAmount()).isZero();
    }

    @Test
    @Tag("S-22-009/D-04003/10")
    @Tag("S-26-009/D-15001/26")
    @DisplayName("支払期限切れで取消済の予約への入金は返金し違約料請求を作らない")
    void refundsPaymentAfterExpiryCancellationWithoutClaim() {
        BankTransferPaymentDecision result = decide(300, 200, 1000, ReservationStatus.RESERVATION_CANCELLED,
            CancelReason.CANCEL_PAYMENT_EXPIRED, PaymentStatus.UNPAID);

        assertThat(result.matchResult()).isEqualTo(MatchResult.MATCH_CANCELLED_DEPOSIT);
        assertThat(result.paidAmount()).isEqualTo(200);
        assertThat(result.paymentStatus()).isEqualTo(PaymentStatus.UNPAID);
        assertThat(result.refundAmount()).isEqualTo(300);
        assertThat(result.refundReason()).isEqualTo(RefundReason.REFUND_CANCELLED_DEPOSIT);
    }

    @Test
    @Tag("S-22-009/D-04003/10")
    @Tag("S-26-009/D-15001/26")
    @DisplayName("期限切れ取消後の初回入金は取消済入金として全額返金する")
    void refundsFirstDepositAfterExpiryCancellation() {
        BankTransferPaymentDecision result = decide(300, 0, 1000, ReservationStatus.RESERVATION_CANCELLED,
            CancelReason.CANCEL_PAYMENT_EXPIRED, PaymentStatus.UNPAID);

        assertThat(result.refundAmount()).isEqualTo(300);
        assertThat(result.refundReason()).isEqualTo(RefundReason.REFUND_CANCELLED_DEPOSIT);
    }

    @Test
    @Tag("S-22-009/D-04003/5")
    @DisplayName("一部入金後に取消した予約への新しい入金は取消済入金として返金する")
    void refundsNewDepositToCancelledReservationAfterPartialPayment() {
        BankTransferPaymentDecision result = decide(300, 200, 1000, ReservationStatus.RESERVATION_CANCELLED,
            CancelReason.CUSTOMER_CANCEL, PaymentStatus.UNPAID);

        assertThat(result.matchResult()).isEqualTo(MatchResult.MATCH_CANCELLED_DEPOSIT);
        assertThat(result.paidAmount()).isEqualTo(200);
        assertThat(result.paymentStatus()).isEqualTo(PaymentStatus.UNPAID);
        assertThat(result.refundAmount()).isEqualTo(300);
        assertThat(result.refundReason()).isEqualTo(RefundReason.REFUND_CANCELLED_DEPOSIT);
    }

    @Test
    @Tag("S-22-009/D-01010/2")
    @Tag("S-26-009/D-15001/8")
    @DisplayName("税込旅行代金を超えた分だけ返金する")
    void refundsOnlyTheOverpaidAmount() {
        BankTransferPaymentDecision result = decide(250, 900, 1000, ReservationStatus.RESERVED, null,
            PaymentStatus.UNPAID);

        assertThat(result.matchResult()).isEqualTo(MatchResult.OVERPAID);
        assertThat(result.paidAmount()).isEqualTo(1150);
        assertThat(result.paymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(result.refundAmount()).isEqualTo(150);
        assertThat(result.refundReason()).isEqualTo(RefundReason.OVERPAYMENT);
    }

    @Test
    @Tag("S-22-009/D-04003/5")
    @Tag("S-26-009/D-15001/5")
    @DisplayName("入金済み予約に出発日後の入金があれば全額返金する")
    void refundsDepositToPaidReservationAfterDeparture() {
        BankTransferPaymentDecision result = BankTransferPaymentRules.decide(DEPARTURE_DATE.plusDays(1),
            DEPARTURE_DATE, 300, 1000, 1000, ReservationStatus.RESERVED, null, PaymentStatus.PAID);

        assertThat(result.matchResult()).isEqualTo(MatchResult.MATCH_PAID_ACCOUNT_DEPOSIT);
        assertThat(result.paidAmount()).isEqualTo(1000);
        assertThat(result.paymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(result.refundAmount()).isEqualTo(300);
        assertThat(result.refundReason()).isEqualTo(RefundReason.AFTER_DEPARTURE_DEPOSIT);
    }

    @Test
    @Tag("S-22-009/D-04003/2")
    @DisplayName("不正な金額または予約取消状態と理由の不一致は拒否する")
    void rejectsInvalidInputs() {
        assertThatThrownBy(() -> decide(0, 0, 1000, ReservationStatus.RESERVED, null, PaymentStatus.UNPAID))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> decide(100, 0, 1000, ReservationStatus.RESERVATION_CANCELLED, null,
            PaymentStatus.UNPAID)).isInstanceOf(IllegalArgumentException.class);
    }

    private static BankTransferPaymentDecision decide(long deposit, long paid, long total,
                                                       ReservationStatus reservationStatus,
                                                       CancelReason cancelReason, PaymentStatus paymentStatus) {
        return BankTransferPaymentRules.decide(DEPOSIT_DATE, DEPARTURE_DATE, deposit, paid, total,
            reservationStatus, cancelReason, paymentStatus);
    }
}
