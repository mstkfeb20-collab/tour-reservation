package com.example.domain.payment;

import com.example.domain.reservation.CardPaymentGateway;

public enum CardPaymentOutcome {
    SUCCEEDED, FAILED, UNKNOWN, CANCELLED;

    public static CardPaymentOutcome from(CardPaymentGateway.Result result) {
        if (result == null || result.status() == CardPaymentGateway.Status.UNKNOWN
            || (result.status() == CardPaymentGateway.Status.SUCCEEDED
                && (result.cardPaymentNo() == null || result.cardPaymentNo().isBlank()))) {
            return UNKNOWN;
        }
        return switch (result.status()) {
            case SUCCEEDED -> SUCCEEDED;
            case FAILED -> FAILED;
            case UNKNOWN -> UNKNOWN;
            case CANCELLED -> CANCELLED;
        };
    }
}
