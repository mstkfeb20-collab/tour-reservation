package com.example.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.application.tx.TransactionBoundary;
import com.example.domain.code.JobExecutionStatus;
import com.example.domain.job.JobId;
import com.example.domain.job.JobLease;
import com.example.domain.job.LeaseAcquisition;
import com.example.domain.job.LeaseLostException;
import com.example.domain.job.RunRecord;
import com.example.infrastructure.config.FoundationConfig;
import com.example.infrastructure.job.JdbcLeaseStore;
import com.example.infrastructure.job.JdbcRunStore;
import com.example.infrastructure.job.JobExecutionPurgeTarget;
import com.example.infrastructure.session.JdbcReceptionTokenStore;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 実行権・実行記録・保持期間切れの削除を実際の PostgreSQL で確かめる（期限の判定はDB時刻）。 */
@Import({FoundationConfig.class, JdbcReceptionTokenStore.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class JobDbTest extends PostgresTestBase {

    static final Duration TERM = Duration.ofMinutes(5);

    @Autowired TransactionBoundary tx;
    @Value("${app.retention.job-execution-years}") int jobExecutionRetentionYears;
    JdbcLeaseStore leases;
    JdbcRunStore runs;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM job_execution");
        leases = new JdbcLeaseStore(jdbc, tx);
        runs = new JdbcRunStore(jdbc);
    }

    private void expire(JobId job) {
        jdbc.update("UPDATE job_execution SET lease_expires_at = clock_timestamp() - interval '1 second' "
            + "WHERE row_kind = 'LEASE' AND job_id = ?", job.name());
    }

    @Test
    @Tag("S-18-001/D-08009/2")
    void 実行権がなければ世代1で作り有効な間は他に渡さない() {
        LeaseAcquisition first = leases.acquire(JobId.J110, "a", TERM, "job:J110");
        assertThat(first.outcome()).isEqualTo(LeaseAcquisition.Outcome.ACQUIRED);
        assertThat(first.lease().generation()).isEqualTo(1);
        assertThat(leases.acquire(JobId.J110, "b", TERM, "job:J110").outcome())
            .isEqualTo(LeaseAcquisition.Outcome.HELD);
        assertThat(leases.isHeldByOther(JobId.J110)).isTrue();
        assertThat(leases.acquire(JobId.J120, "b", TERM, "job:J120").outcome())
            .isEqualTo(LeaseAcquisition.Outcome.ACQUIRED);
    }

    @Test
    @Tag("S-18-001/D-08009/2")
    void 期限切れは引き継ぎ世代を増やし旧実行は延長も解放もできない() {
        JobLease old = leases.acquire(JobId.J110, "a", TERM, "x").lease();
        expire(JobId.J110);
        assertThat(leases.isHeldByOther(JobId.J110)).isFalse();
        assertThat(leases.extend(old, TERM, "x")).isFalse();
        JobLease taken = leases.acquire(JobId.J110, "b", TERM, "x").lease();
        assertThat(taken.generation()).isEqualTo(2);
        assertThat(leases.extend(old, TERM, "x")).isFalse();
        assertThat(leases.release(old, "x")).isFalse();
        assertThat(leases.extend(taken, TERM, "x")).isTrue();
        assertThat(leases.isHeldByOther(JobId.J110)).isTrue();
        assertThatThrownBy(() -> tx.required(() -> {
            leases.requireValid(old);
            return null;
        })).isInstanceOf(LeaseLostException.class);
        tx.required(() -> {
            leases.requireValid(taken);
            return null;
        });
    }

    @Test
    @Tag("S-18-001/D-08009/2")
    void 解放すると行と世代は残り次の取得で世代が進む() {
        JobLease lease = leases.acquire(JobId.J110, "a", TERM, "x").lease();
        assertThat(leases.release(lease, "x")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM job_execution WHERE row_kind = 'LEASE'", Integer.class))
            .isEqualTo(1);
        assertThat(leases.isHeldByOther(JobId.J110)).isFalse();
        assertThat(leases.release(lease, "x")).isFalse();
        assertThat(leases.acquire(JobId.J110, "b", TERM, "x").lease().generation()).isEqualTo(2);
    }

    @Test
    @Tag("S-18-001/D-08009/3")
    void 実行権の確認はトランザクションの中でだけできる() {
        JobLease lease = leases.acquire(JobId.J110, "a", TERM, "x").lease();
        assertThatThrownBy(() -> leases.requireValid(lease)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @Tag("S-18-001/D-08009/8")
    void ロックを待ちきれなければ取得したとみなさず競合として返す() throws Exception {
        leases.acquire(JobId.J110, "a", TERM, "x");
        expire(JobId.J110);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Future<?> holder = pool.submit(() -> tx.requiresNew(() -> {
            jdbc.queryForList("SELECT 1 FROM job_execution WHERE row_kind = 'LEASE' AND job_id = 'J110' FOR UPDATE");
            locked.countDown();
            try {
                done.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        }));
        try {
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(leases.acquire(JobId.J110, "b", TERM, "x").outcome())
                .isEqualTo(LeaseAcquisition.Outcome.CONTENDED);
        } finally {
            done.countDown();
            holder.get(10, TimeUnit.SECONDS);
            pool.shutdown();
        }
        assertThat(leases.acquire(JobId.J110, "b", TERM, "x").outcome()).isEqualTo(LeaseAcquisition.Outcome.ACQUIRED);
    }

    @Test
    @Tag("S-18-001/D-08014/2")
    void 実行記録の開始と更新と取得() {
        LocalDate d = LocalDate.of(2026, 12, 6);
        RunRecord r1 = runs.start(JobId.J160, d, 1, null, 0, "job:J160");
        assertThat(r1.status()).isEqualTo(JobExecutionStatus.RUNNING);
        assertThatThrownBy(() -> runs.start(JobId.J160, d, 1, null, 0, "x")).isInstanceOf(DuplicateKeyException.class);
        runs.saveProgress(r1.id(), "{\"next\":\"a\"}", 5, "x");
        assertThat(runs.latestResumable(JobId.J160)).hasValueSatisfying(r -> {
            assertThat(r.id()).isEqualTo(r1.id());
            assertThat(r.deletedCount()).isEqualTo(5);
            assertThat(r.resumePoint()).contains("\"next\"");
        });
        runs.markTakenOver(r1.id(), "x");
        assertThat(runs.latest(JobId.J160, d).orElseThrow().status()).isEqualTo(JobExecutionStatus.RETRYABLE);
        RunRecord r2 = runs.start(JobId.J160, d, 2, r1.resumePoint(), 5, "x");
        assertThat(runs.latest(JobId.J160, d).orElseThrow().id()).isEqualTo(r2.id());
        assertThat(runs.latestResumable(JobId.J160)).hasValueSatisfying(r -> assertThat(r.runNo()).isEqualTo(2));
        runs.finish(r2.id(), JobExecutionStatus.SUCCEEDED, "x");
        assertThat(runs.hasSucceeded(JobId.J160, d)).isTrue();
        assertThat(runs.hasSucceeded(JobId.J160, d.plusDays(1))).isFalse();
        assertThat(runs.latestResumable(JobId.J160)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT finished_at IS NOT NULL FROM job_execution WHERE job_execution_id = ?",
            Boolean.class, r2.id())).isTrue();
        assertThat(runs.latestResumable(JobId.J110)).isEmpty();
    }

    @Test
    @Tag("S-18-001/D-08014/1")
    void 再開できる実行は最新の回だけで業務日付の新しいものが先() {
        runs.start(JobId.J160, LocalDate.of(2026, 12, 4), 1, null, 0, "x");
        RunRecord old = runs.start(JobId.J160, LocalDate.of(2026, 12, 5), 1, null, 0, "x");
        runs.finish(old.id(), JobExecutionStatus.NEEDS_CHECK, "x");
        RunRecord retry = runs.start(JobId.J160, LocalDate.of(2026, 12, 5), 2, null, 0, "x");
        runs.finish(retry.id(), JobExecutionStatus.RETRYABLE, "x");
        assertThat(runs.latestResumable(JobId.J160).orElseThrow().businessDate()).isEqualTo(LocalDate.of(2026, 12, 5));
    }

    @Test
    @Tag("S-22-014/D-05009/14")
    void 完了から一年を過ぎた正常終了の記録とそれ以前の回だけを消す() {
        JobExecutionPurgeTarget target = new JobExecutionPurgeTarget(jdbc, jobExecutionRetentionYears);
        LocalDate d = LocalDate.of(2025, 1, 1);
        RunRecord failed = runs.start(JobId.J110, d, 1, null, 0, "x");
        runs.finish(failed.id(), JobExecutionStatus.RETRYABLE, "x");
        RunRecord ok = runs.start(JobId.J110, d, 2, null, 0, "x");
        runs.finish(ok.id(), JobExecutionStatus.SUCCEEDED, "x");
        RunRecord pending = runs.start(JobId.J120, d, 1, null, 0, "x");
        runs.finish(pending.id(), JobExecutionStatus.NEEDS_CHECK, "x");
        RunRecord recent = runs.start(JobId.J130, d, 1, null, 0, "x");
        runs.finish(recent.id(), JobExecutionStatus.SUCCEEDED, "x");
        leases.acquire(JobId.J110, "a", TERM, "x");
        jdbc.update("UPDATE job_execution SET finished_at = ? WHERE job_execution_id IN (?, ?, ?)",
            java.sql.Timestamp.from(Instant.parse("2025-06-01T00:00:00Z")), failed.id(), ok.id(), pending.id());
        jdbc.update("UPDATE job_execution SET finished_at = ? WHERE job_execution_id = ?",
            java.sql.Timestamp.from(Instant.parse("2026-06-01T00:00:00Z")), recent.id());

        Instant asOf = Instant.parse("2026-12-07T00:00:00Z");
        assertThat(target.name()).isEqualTo("job_execution");
        assertThat(target.purge(asOf, 1)).isEqualTo(1);
        assertThat(target.purge(asOf, 1000)).isEqualTo(1);
        assertThat(target.purge(asOf, 1000)).isZero();
        assertThat(jdbc.queryForList("SELECT job_id, row_kind FROM job_execution ORDER BY job_execution_id"))
            .extracting(m -> m.get("job_id") + ":" + m.get("row_kind"))
            .containsExactlyInAnyOrder("J120:RUN", "J130:RUN", "J110:LEASE");
    }

    @Test
    @Tag("S-22-014/D-05009/14")
    void 完了の日時がちょうど一年前の時点では消さない() {
        JobExecutionPurgeTarget target = new JobExecutionPurgeTarget(jdbc, jobExecutionRetentionYears);
        RunRecord ok = runs.start(JobId.J110, LocalDate.of(2025, 12, 6), 1, null, 0, "x");
        runs.finish(ok.id(), JobExecutionStatus.SUCCEEDED, "x");
        Instant finished = Instant.parse("2025-12-06T00:00:00Z");
        jdbc.update("UPDATE job_execution SET finished_at = ? WHERE job_execution_id = ?",
            java.sql.Timestamp.from(finished), ok.id());
        assertThat(target.purge(Instant.parse("2026-12-06T00:00:00Z"), 10)).isZero();
        assertThat(target.purge(Instant.parse("2026-12-06T00:00:01Z"), 10)).isEqualTo(1);
    }

    @Test
    void 保持期間の設定を変えると削除対象が変わる() {
        RunRecord ok = runs.start(JobId.J110, LocalDate.of(2025, 6, 1), 1, null, 0, "x");
        runs.finish(ok.id(), JobExecutionStatus.SUCCEEDED, "x");
        jdbc.update("UPDATE job_execution SET finished_at = ? WHERE job_execution_id = ?",
            java.sql.Timestamp.from(Instant.parse("2025-06-01T00:00:00Z")), ok.id());
        Instant asOf = Instant.parse("2026-12-07T00:00:00Z");

        assertThat(new JobExecutionPurgeTarget(jdbc, 2).purge(asOf, 10)).isZero();
        assertThat(new JobExecutionPurgeTarget(jdbc, 1).purge(asOf, 10)).isEqualTo(1);
        assertThatThrownBy(() -> new JobExecutionPurgeTarget(jdbc, 0))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
