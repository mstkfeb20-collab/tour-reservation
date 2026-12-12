package com.example.application.member;

import com.example.domain.member.MemberWithdrawalStore.Reservation;
import java.util.List;

public record MemberWithdrawalResult(Status status, String memberName, List<Reservation> blockingReservations) {

    public MemberWithdrawalResult {
        blockingReservations = List.copyOf(blockingReservations);
    }

    public enum Status {
        WITHDRAWN,
        READY,
        BLOCKED,
        INVALID_INPUT,
        RETRY,
        MEMBER_NOT_FOUND
    }
}
