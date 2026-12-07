package com.example.application.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.application.FakeTransactionBoundary;
import com.example.application.MutableClock;
import com.example.application.log.AppLogger;
import com.example.domain.code.JobExecutionStatus;
import com.example.domain.job.JobExitCode;
import com.example.domain.job.JobId;
import com.example.domain.job.PurgeTarget;
import com.example.domain.job.RunRecord;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class RetentionPurgeJobTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 7);

    final JobFakes.Leases leases = new JobFakes.Leases();
    final JobFakes.Runs runs = new JobFakes.Runs();
    final FakeTransactionBoundary tx = new FakeTransactionBoundary();
    final MutableClock clock = new MutableClock(Instant.parse("2026-12-06T17:00:00Z")); // 02:00 JST

    class Target implements PurgeTarget {
        final String name;
        int remaining;
        final List<Integer> limits = new ArrayList<>();
        Duration costPerCall = Duration.ZERO;
        RuntimeException failAfter;
        int calls;

        Target(String name, int remaining) {
            this.name = name;
            this.remaining = remaining;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public int purge(Instant asOf, int limit) {
            tx.requireTransaction();
            calls++;
            if (failAfter != null && calls > 1) {
                throw failAfter;
            }
            limits.add(limit);
            int n = Math.min(limit, remaining);
            remaining -= n;
            clock.advance(costPerCall);
            return n;
        }
    }

    @org.junit.jupiter.api.BeforeEach
    void predecessorDone() {
        runs.add(JobId.J150, TODAY, 1, JobExecutionStatus.SUCCEEDED, null, 0);
        runs.add(JobId.J150, TODAY.minusDays(1), 1, JobExecutionStatus.SUCCEEDED, null, 0);
    }

    JobExitCode run(JobRequest request, PurgeTarget... targets) {
        JobRunner runner = new JobRunner(leases, runs, tx, clock, new AppLogger((l, s) -> { }, clock),
            LeasePolicy.STANDARD, (p, t) -> () -> { }, e -> false, () -> "o", () -> "c",
            List.of(new RetentionPurgeJob(List.of(targets), clock)));
        return runner.run(request);
    }

    RunRecord jobRow() {
        return runs.rows.stream().filter(r -> r.jobId() == JobId.J160).findFirst().orElseThrow();
    }

    @Test
    @Tag("S-23-006/D-12005/1")
    void 千件ずつ削除し件数と再開点を同じコミットで保存する() {
        Target a = new Target("a_rows", 2500);
        Target b = new Target("b_rows", 10);
        assertThat(run(JobRequest.scheduled(JobId.J160), a, b)).isEqualTo(JobExitCode.NORMAL);
        assertThat(a.limits).containsExactly(1000, 1000, 1000);
        assertThat(b.limits).containsExactly(1000);
        assertThat(runs.rows.stream().filter(r -> r.jobId() == JobId.J160).toList()).singleElement().satisfies(r -> {
            assertThat(r.status()).isEqualTo(JobExecutionStatus.SUCCEEDED);
            assertThat(r.deletedCount()).isEqualTo(2510);
            assertThat(r.resumePoint()).isEqualTo("{\"next\":null}");
        });
    }

    @Test
    @Tag("S-23-006/D-12005/1")
    void ちょうど千件のときは空振りを確かめるまで続ける() {
        Target a = new Target("a_rows", 1000);
        run(JobRequest.scheduled(JobId.J160), a);
        assertThat(a.limits).hasSize(2);
        assertThat(jobRow().deletedCount()).isEqualTo(1000);
    }

    @Test
    @Tag("S-23-006/D-12005/1")
    void 七時を過ぎたら切り上げて再開点を残し一時障害にする() {
        Target a = new Target("a_rows", 5000);
        a.costPerCall = Duration.ofHours(2).plusMinutes(30);
        Target b = new Target("b_rows", 10);
        assertThat(run(JobRequest.scheduled(JobId.J160), a, b)).isEqualTo(JobExitCode.RETRYABLE);
        assertThat(a.limits).hasSize(2); // 02:00 → 04:30 → 07:00 で止まる
        assertThat(b.calls).isZero();
        assertThat(jobRow().status()).isEqualTo(JobExecutionStatus.RETRYABLE);
        assertThat(jobRow().resumePoint()).isEqualTo("{\"next\":\"a_rows\"}");
        assertThat(jobRow().deletedCount()).isEqualTo(2000);
    }

    @Test
    @Tag("S-23-006/D-12005/1")
    void 翌日の起動は再開点の対象から続け削除済みを数え直さない() {
        runs.add(JobId.J160, TODAY.minusDays(1), 1, JobExecutionStatus.RETRYABLE, "{\"next\":\"b_rows\"}", 2000);
        Target a = new Target("a_rows", 9);
        Target b = new Target("b_rows", 5);
        assertThat(run(JobRequest.scheduled(JobId.J160), a, b)).isEqualTo(JobExitCode.NORMAL);
        assertThat(a.calls).isZero();
        assertThat(b.calls).isEqualTo(1);
        assertThat(runs.latest(JobId.J160, TODAY.minusDays(1)).orElseThrow().deletedCount()).isEqualTo(2005);
    }

    @Test
    @Tag("S-23-006/D-12005/1")
    void 手動の再実行には時刻の打切りがない() {
        runs.add(JobId.J160, TODAY.minusDays(1), 1, JobExecutionStatus.NEEDS_CHECK, null, 0);
        Target a = new Target("a_rows", 3000);
        a.costPerCall = Duration.ofHours(6);
        assertThat(run(JobRequest.rerun(JobId.J160, TODAY.minusDays(1)), a)).isEqualTo(JobExitCode.NORMAL);
        assertThat(a.limits).hasSize(4);
    }

    @Test
    @Tag("S-23-006/D-12005/1")
    void 途中の失敗は削除済みの分を残して一時障害または異常で終わる() {
        Target a = new Target("a_rows", 5000);
        a.failAfter = new IllegalStateException("x");
        assertThat(run(JobRequest.scheduled(JobId.J160), a)).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(jobRow().deletedCount()).isEqualTo(1000);
        assertThat(jobRow().resumePoint()).isEqualTo("{\"next\":\"a_rows\"}");
    }

    @Test
    void 削除中に実行権を失えば次の削除をしない() {
        Target a = new Target("a_rows", 5000) {
        };
        a.costPerCall = Duration.ZERO;
        Target b = new Target("b_rows", 0) {
            @Override
            public int purge(Instant asOf, int limit) {
                leases.valid = false;
                return 1000;
            }
        };
        assertThat(run(JobRequest.scheduled(JobId.J160), b, a)).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(a.calls).isZero();
    }

    @Test
    void 削除対象の名前と再開点の検査() {
        assertThatThrownBy(() -> new RetentionPurgeJob(List.of(new Target("A-b", 0)), clock))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RetentionPurgeJob(List.of(new Target("a", 0), new Target("a", 0)), clock))
            .isInstanceOf(IllegalArgumentException.class);
        runs.add(JobId.J160, TODAY.minusDays(1), 1, JobExecutionStatus.RETRYABLE, "{\"next\":\"zzz\"}", 0);
        assertThat(run(JobRequest.scheduled(JobId.J160), new Target("a", 0))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(new RetentionPurgeJob(List.of(), clock).jobId()).isEqualTo(JobId.J160);
    }
}
