package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 帳票出力履歴（S-16-017）。1回の出力（RUN）とその出力対象（TARGET）を同じテーブルに持つ。外部キーは張らない。 */
@Entity
@Table(name = "report_output")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReportOutputEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long reportOutputId;
    private String rowKind;
    private String reportId;
    private LocalDate businessDate;
    private Short outputNo;
    private String destination;
    private Integer targetCount;
    private String targetType;
    private Long targetId;
    private String status;
    @Embedded
    private Audit audit;
}
