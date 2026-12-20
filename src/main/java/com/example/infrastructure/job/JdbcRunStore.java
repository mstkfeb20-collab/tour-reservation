package com.example.infrastructure.job;

import com.example.domain.code.Codes;
import com.example.domain.code.JobExecutionRowKind;
import com.example.domain.code.JobExecutionStatus;
import com.example.domain.job.JobId;
import com.example.domain.job.RunRecord;
import com.example.domain.job.RunStore;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/** ジョブ実行記録のJDBC実装（S-16-016/D-05001/1）。(ジョブID, 業務日付, 実行回数) の一意制約で、同じ回の二重作成を防ぐ。 */
public final class JdbcRunStore implements RunStore {

    private static final String COLUMNS =
        "job_execution_id, job_id, business_date, run_no, status, resume_point::text AS resume_point, deleted_count";

    private static final RowMapper<RunRecord> MAPPER = JdbcRunStore::map;

    private final JdbcTemplate jdbc;

    public JdbcRunStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static RunRecord map(ResultSet rs, int row) throws SQLException {
        return new RunRecord(rs.getLong("job_execution_id"), JobId.valueOf(rs.getString("job_id")),
            rs.getObject("business_date", LocalDate.class), rs.getInt("run_no"),
            Codes.of(JobExecutionStatus.class, rs.getString("status")), rs.getString("resume_point"),
            rs.getInt("deleted_count"));
    }

    @Override
    public Optional<RunRecord> latest(JobId jobId, LocalDate businessDate) {
        return first(jdbc.query(
            "SELECT " + COLUMNS + " FROM job_execution WHERE row_kind = ? AND job_id = ? AND business_date = ? "
                + "ORDER BY run_no DESC LIMIT 1",
            MAPPER, JobExecutionRowKind.RUN.code(), jobId.name(), Date.valueOf(businessDate)));
    }

    @Override
    public Optional<RunRecord> latestResumable(JobId jobId) {
        return first(jdbc.query(
            "SELECT " + COLUMNS + " FROM job_execution r WHERE r.row_kind = ? AND r.job_id = ? "
                + "AND r.status IN (?, ?) AND r.run_no = ("
                + "SELECT max(m.run_no) FROM job_execution m WHERE m.row_kind = ? AND m.job_id = r.job_id "
                + "AND m.business_date = r.business_date) ORDER BY r.business_date DESC LIMIT 1",
            MAPPER, JobExecutionRowKind.RUN.code(), jobId.name(), JobExecutionStatus.RUNNING.code(),
            JobExecutionStatus.RETRYABLE.code(), JobExecutionRowKind.RUN.code()));
    }

    @Override
    public boolean hasSucceeded(JobId jobId, LocalDate businessDate) {
        Integer count = jdbc.queryForObject(
            "SELECT count(*) FROM job_execution WHERE row_kind = ? AND job_id = ? AND business_date = ? "
                + "AND status = ?",
            Integer.class, JobExecutionRowKind.RUN.code(), jobId.name(), Date.valueOf(businessDate),
            JobExecutionStatus.SUCCEEDED.code());
        return count != null && count > 0;
    }

    @Override
    public RunRecord start(JobId jobId, LocalDate businessDate, int runNo, String resumePoint, int deletedCount,
                           String actor) {
        long id = jdbc.queryForObject(
            "INSERT INTO job_execution (row_kind, job_id, business_date, run_no, status, resume_point, "
                + "deleted_count, started_at, created_by, updated_by) "
                + "VALUES (?, ?, ?, ?, ?, ?::jsonb, ?, clock_timestamp(), ?, ?) RETURNING job_execution_id",
            Long.class, JobExecutionRowKind.RUN.code(), jobId.name(), Date.valueOf(businessDate), runNo,
            JobExecutionStatus.RUNNING.code(), resumePoint, deletedCount, actor, actor);
        return new RunRecord(id, jobId, businessDate, runNo, JobExecutionStatus.RUNNING, resumePoint, deletedCount);
    }

    @Override
    public void markTakenOver(long id, String actor) {
        jdbc.update(
            "UPDATE job_execution SET status = ?, updated_at = clock_timestamp(), updated_by = ? "
                + "WHERE row_kind = ? AND job_execution_id = ? AND status = ?",
            JobExecutionStatus.RETRYABLE.code(), actor, JobExecutionRowKind.RUN.code(), id,
            JobExecutionStatus.RUNNING.code());
    }

    @Override
    public void saveProgress(long id, String resumePoint, int deletedCount, String actor) {
        jdbc.update(
            "UPDATE job_execution SET resume_point = ?::jsonb, deleted_count = ?, updated_at = clock_timestamp(), "
                + "updated_by = ? WHERE row_kind = ? AND job_execution_id = ?",
            resumePoint, deletedCount, actor, JobExecutionRowKind.RUN.code(), id);
    }

    @Override
    public void finish(long id, JobExecutionStatus status, String actor) {
        jdbc.update(
            "UPDATE job_execution SET status = ?, finished_at = clock_timestamp(), updated_at = clock_timestamp(), "
            + "updated_by = ? WHERE row_kind = ? AND job_execution_id = ?",
            status.code(), actor, JobExecutionRowKind.RUN.code(), id);
    }

    private static Optional<RunRecord> first(List<RunRecord> rows) {
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }
}
