package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import com.example.domain.code.OutboundRequestStatus;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** メール・返金等の送信要求（S-16-014）。主キーの要求IDはシステムが UUID で採番する。 */
@Entity
@Table(name = "outbound_request")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class OutboundRequestEntity {

    @Id
    private UUID requestId;
    private String requestKey;
    private String requestType;
    private Long refundId;
    private String paymentOrderNo;
    @JdbcTypeCode(SqlTypes.JSON)
    private String payload;
    @Builder.Default
    private String status = OutboundRequestStatus.PENDING.code();
    @Builder.Default
    private Short attemptCount = 0;
    private Instant nextAttemptAt;
    private String resultCode;
    private Instant completedAt;
    private Instant handledAt;
    @Embedded
    private Audit audit;
}
