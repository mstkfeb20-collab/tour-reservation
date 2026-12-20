package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import com.example.domain.code.SessionStatus;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 共有DBセッション（S-16-019）。主キーはセッションIDの SHA-256（16進64文字）。平文は保存せず、ログにも出さない。 */
@Entity
@Table(name = "app_session")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AppSessionEntity {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    private String sessionHash;
    private Long memberId;
    @Builder.Default
    private String status = SessionStatus.ACTIVE.code();
    private String endReason;
    @Builder.Default
    private Instant lastActivityAt = Instant.now();
    private Instant endedAt;
    @Embedded
    private Audit audit;
}
