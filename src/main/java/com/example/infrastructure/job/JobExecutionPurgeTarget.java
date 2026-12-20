package com.example.infrastructure.job;

import com.example.domain.code.JobExecutionRowKind;
import com.example.domain.code.JobExecutionStatus;
import com.example.domain.job.PurgeTarget;
import com.example.domain.time.BusinessTime;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * job_execution の実行記録の保持期間切れの削除（S-20-001/D-05009/14）。保持期間を過ぎた正常終了の実行記録と、
 * それより前の回の記録だけを消す。未解決（実行中・要確認・一時障害・異常）の記録と、実行権の行は消さない。
 */
public final class JobExecutionPurgeTarget implements PurgeTarget {

    @Override
    public String name() {
        return "job_execution";
    }

    private final JdbcTemplate jdbc;
    private final int retentionYears;

    public JobExecutionPurgeTarget(JdbcTemplate jdbc, int retentionYears) {
        if (retentionYears < 1) {
            throw new IllegalArgumentException("job execution retention must be positive");
        }
        this.jdbc = jdbc;
        this.retentionYears = retentionYears;
    }

    @Override
    public int purge(Instant asOf, int limit) {
        Instant threshold = asOf.atZone(BusinessTime.JST).minusYears(retentionYears).toInstant();
        return jdbc.update(
            "DELETE FROM job_execution WHERE job_execution_id IN ("
                + "SELECT r.job_execution_id FROM job_execution r WHERE r.row_kind = ? AND EXISTS ("
                + "SELECT 1 FROM job_execution s WHERE s.row_kind = ? AND s.job_id = r.job_id "
                + "AND s.business_date = r.business_date AND s.status = ? AND s.run_no >= r.run_no "
                + "AND s.finished_at < ?) ORDER BY r.job_execution_id LIMIT ?)",
            JobExecutionRowKind.RUN.code(), JobExecutionRowKind.RUN.code(), JobExecutionStatus.SUCCEEDED.code(),
            Timestamp.from(threshold), limit);
    }
}
