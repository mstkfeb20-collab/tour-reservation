package com.example.domain.outbound;

import com.example.domain.code.OutboundRequestStatus;
import com.example.domain.code.OutboundRequestType;
import java.time.Instant;
import java.util.UUID;

/** 保存済みの送信要求。attemptCount は送信を始めた回数（初回を含む）。 */
public record OutboundRequest(
    UUID requestId, String requestKey, OutboundRequestType type, Long refundId, String paymentOrderNo,
    String payload, OutboundRequestStatus status, int attemptCount, Instant nextAttemptAt, String resultCode,
    Instant completedAt) {
}
