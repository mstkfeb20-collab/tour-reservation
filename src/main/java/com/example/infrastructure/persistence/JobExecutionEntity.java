package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** ジョブ実行状態（S-16-016）。実行権の行（LEASE）と業務日付別の実行記録（RUN）を同じテーブルに持つ。 */
@Entity
@Table(name = "job_execution")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class JobExecutionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long jobExecutionId;
    private String rowKind;
    private String jobId;
    private String leaseOwner;
    private Long leaseGeneration;
    private Instant leaseExpiresAt;
    private LocalDate businessDate;
    private Short runNo;
    private String status;
    @JdbcTypeCode(SqlTypes.JSON)
    private String resumePoint;
    private Integer deletedCount;
    private Instant startedAt;
    private Instant finishedAt;
    @Embedded
    private Audit audit;
}
