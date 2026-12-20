package com.example.infrastructure.job;

import com.example.application.tx.TransactionBoundary;
import com.example.domain.job.JobId;
import com.example.domain.job.JobLease;
import com.example.domain.job.LeaseAcquisition;
import com.example.domain.job.LeaseLostException;
import com.example.domain.job.LeaseStore;
import com.example.domain.code.JobExecutionRowKind;
import java.time.Duration;
import java.util.List;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 実行権のJDBC実装（S-18-001/D-08009）。実行権の行は FOR UPDATE でロックし、期限の判定はロックした後の
 * DB時刻（clock_timestamp）で行う。取得・延長・解放はそれぞれ独自のトランザクション。
 * ロックを待ちすぎない（lock_timeout）。待ちきれなければ CONTENDED とし、取得したとみなさない。
 */
public final class JdbcLeaseStore implements LeaseStore {

    private static final String LOCK_NOT_AVAILABLE = "55P03";

    private record Row(String owner, long generation, boolean valid) {
    }

    private final JdbcTemplate jdbc;
    private final TransactionBoundary tx;

    public JdbcLeaseStore(JdbcTemplate jdbc, TransactionBoundary tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    @Override
    public LeaseAcquisition acquire(JobId jobId, String owner, Duration term, String actor) {
        try {
            return tx.requiresNew(() -> doAcquire(jobId, owner, term, actor));
        } catch (CannotAcquireLockException e) {
            return LeaseAcquisition.contended();
        } catch (UncategorizedSQLException e) {
            if (LOCK_NOT_AVAILABLE.equals(e.getSQLException().getSQLState())) {
                return LeaseAcquisition.contended();
            }
            throw e;
        }
    }

    private LeaseAcquisition doAcquire(JobId jobId, String owner, Duration term, String actor) {
        jdbc.execute("SET LOCAL lock_timeout = '3s'");
        Row row = lock(jobId);
        if (row == null) {
            int inserted = jdbc.update(
                "INSERT INTO job_execution (row_kind, job_id, lease_owner, lease_generation, lease_expires_at, "
                    + "created_by, updated_by) VALUES (?, ?, ?, 1, clock_timestamp() + ? * interval '1 millisecond', "
                    + "?, ?) ON CONFLICT DO NOTHING",
                JobExecutionRowKind.LEASE.code(), jobId.name(), owner, term.toMillis(), actor, actor);
            return inserted == 1
                ? LeaseAcquisition.acquired(new JobLease(jobId, owner, 1))
                : LeaseAcquisition.contended();
        }
        if (row.owner() != null && row.valid()) {
            return LeaseAcquisition.held();
        }
        long generation = row.generation() + 1;
        jdbc.update(
            "UPDATE job_execution SET lease_owner = ?, lease_generation = ?, "
                + "lease_expires_at = clock_timestamp() + ? * interval '1 millisecond', "
                + "updated_at = clock_timestamp(), updated_by = ? "
                + "WHERE row_kind = ? AND job_id = ?",
            owner, generation, term.toMillis(), actor, JobExecutionRowKind.LEASE.code(), jobId.name());
        return LeaseAcquisition.acquired(new JobLease(jobId, owner, generation));
    }

    @Override
    public boolean extend(JobLease lease, Duration term, String actor) {
        return tx.requiresNew(() -> {
            jdbc.execute("SET LOCAL lock_timeout = '3s'");
            if (!matches(lock(lease.jobId()), lease)) {
                return false;
            }
            jdbc.update(
                "UPDATE job_execution SET lease_expires_at = clock_timestamp() + ? * interval '1 millisecond', "
                    + "updated_at = clock_timestamp(), updated_by = ? WHERE row_kind = ? AND job_id = ?",
                term.toMillis(), actor, JobExecutionRowKind.LEASE.code(), lease.jobId().name());
            return true;
        });
    }

    @Override
    public boolean release(JobLease lease, String actor) {
        return tx.requiresNew(() -> {
            jdbc.execute("SET LOCAL lock_timeout = '3s'");
            if (!matches(lock(lease.jobId()), lease)) {
                return false;
            }
            jdbc.update(
                "UPDATE job_execution SET lease_owner = NULL, lease_expires_at = clock_timestamp(), "
                    + "updated_at = clock_timestamp(), updated_by = ? WHERE row_kind = ? AND job_id = ?",
                actor, JobExecutionRowKind.LEASE.code(), lease.jobId().name());
            return true;
        });
    }

    @Override
    public boolean isHeldByOther(JobId jobId) {
        Integer count = jdbc.queryForObject(
            "SELECT count(*) FROM job_execution WHERE row_kind = ? AND job_id = ? "
                + "AND lease_owner IS NOT NULL AND lease_expires_at > clock_timestamp()",
            Integer.class, JobExecutionRowKind.LEASE.code(), jobId.name());
        return count != null && count > 0;
    }

    @Override
    public void requireValid(JobLease lease) {
        tx.requireTransaction();
        if (!matches(lock(lease.jobId()), lease)) {
            throw new LeaseLostException(lease);
        }
    }

    private static boolean matches(Row row, JobLease lease) {
        return row != null && lease.owner().equals(row.owner()) && row.generation() == lease.generation()
            && row.valid();
    }

    private Row lock(JobId jobId) {
        List<Row> rows = jdbc.query(
            "SELECT lease_owner, lease_generation, lease_expires_at > clock_timestamp() AS valid "
                + "FROM job_execution WHERE row_kind = ? AND job_id = ? FOR UPDATE",
            (rs, n) -> new Row(rs.getString("lease_owner"), rs.getLong("lease_generation"), rs.getBoolean("valid")),
            JobExecutionRowKind.LEASE.code(), jobId.name());
        return rows.isEmpty() ? null : rows.get(0);
    }
}
