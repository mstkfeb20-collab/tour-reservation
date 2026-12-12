package com.example.domain.reservation;

import java.time.LocalDate;
import java.util.Objects;

/** 振込期限と、その日に振込を選択できるかを示す結果。 */
public record BankTransferTerms(LocalDate paymentDeadline, boolean available) {

    public BankTransferTerms {
        Objects.requireNonNull(paymentDeadline);
    }
}
