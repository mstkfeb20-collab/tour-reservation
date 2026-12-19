package com.example.domain.payment;

import com.example.domain.code.PaymentOrderStatus;

public final class CardPaymentOrderRules {
    public enum NextAction {
        COMPLETED, CANCELLED, FAILED, CANCEL_UNRESERVED, INQUIRE
    }

    private CardPaymentOrderRules() {
    }

    public static boolean awaitsResult(PaymentOrderStatus status) {
        return status == PaymentOrderStatus.PENDING || status == PaymentOrderStatus.UNKNOWN
            || status == PaymentOrderStatus.SUCCEEDED;
    }

    public static boolean canRetry(PaymentOrderStatus status, int attempts) {
        return status == PaymentOrderStatus.FAILED && attempts < 3;
    }

    public static boolean retryableStatus(PaymentOrderStatus status) {
        return status == PaymentOrderStatus.FAILED;
    }

    public static NextAction nextAction(PaymentOrderStatus status, Long reservationId, String reservationNo) {
        if (reservationId != null && reservationNo != null) {
            return NextAction.COMPLETED;
        }
        return switch (status) {
            case CANCELLED -> NextAction.CANCELLED;
            case FAILED -> NextAction.FAILED;
            case SUCCEEDED -> NextAction.CANCEL_UNRESERVED;
            case PENDING, UNKNOWN -> NextAction.INQUIRE;
        };
    }

    public static boolean canMarkUnknown(PaymentOrderStatus status, Long reservationId) {
        return reservationId == null && status != PaymentOrderStatus.CANCELLED && status != PaymentOrderStatus.FAILED;
    }
}
