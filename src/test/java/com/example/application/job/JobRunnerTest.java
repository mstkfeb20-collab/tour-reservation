package com.example.application.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.application.FakeTransactionBoundary;
import com.example.application.MutableClock;
import com.example.application.log.AppLogger;
import com.example.domain.code.JobExecutionStatus;
import com.example.domain.job.JobExitCode;
import com.example.domain.job.JobId;
import com.example.domain.job.JobLease;
import com.example.domain.job.LeaseAcquisition;
import com.example.domain.job.LeaseLostException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class JobRunnerTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 7);
    static final LocalDate YESTERDAY = TODAY.minusDays(1);

    static final class TransientFailure extends RuntimeException {
        TransientFailure(String message) {
            super(message);
        }
    }

    final JobFakes.Leases leases = new JobFakes.Leases();
    final JobFakes.Runs runs = new JobFakes.Runs();
    final FakeTransactionBoundary tx = new FakeTransactionBoundary();
    final MutableClock clock = new MutableClock(Instant.parse("2026-12-07T01:00:00Z"));
    final List<String> lines = new ArrayList<>();
    final List<Runnable> heartbeats = new ArrayList<>();
    boolean heartbeatCancelled;
    Runnable onCorrelation = () -> { };
    Function<JobContext, JobExecutionStatus> work = c -> JobExecutionStatus.SUCCEEDED;
    final List<JobContext> seen = new ArrayList<>();

    @BeforeEach
    void setUp() {
        leases.extendResult = true;
    }

    JobRunner runner(JobId job) {
        HeartbeatScheduler scheduler = (period, task) -> {
            assertThat(period).isEqualTo(Duration.ofMinutes(1));
            heartbeats.add(task);
            return () -> heartbeatCancelled = true;
        };
        JobBody body = new JobBody() {
            @Override
            public JobId jobId() {
                return job;
            }

            @Override
            public JobExecutionStatus run(JobContext context) {
                seen.add(context);
                return work.apply(context);
            }
        };
        AtomicInteger ids = new AtomicInteger();
        return new JobRunner(leases, runs, tx, clock,
            new AppLogger((level, line) -> lines.add(level + "|" + line), clock), LeasePolicy.STANDARD, scheduler,
            e -> e instanceof TransientFailure, () -> "owner-" + ids.incrementAndGet(), () -> {
                onCorrelation.run();
                return "corr";
            }, List.of(body));
    }

    void clearRuns() {
        runs.rows.clear();
    }

    /** J160 の前のジョブ（J150）が両方の業務日付で終わっている状態にする。 */
    void predecessorDone() {
        runs.add(JobId.J150, TODAY, 1, JobExecutionStatus.SUCCEEDED, null, 0);
        runs.add(JobId.J150, YESTERDAY, 1, JobExecutionStatus.SUCCEEDED, null, 0);
    }

    boolean notified() {
        return lines.stream().anyMatch(l -> l.contains("JOB_ABNORMAL"));
    }

    @Test
    @Tag("S-18-001/D-08009/1")
    void 正常に終わると実行記録が正常終了になり実行権を解放する() {
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
        assertThat(runs.rows).singleElement().satisfies(r -> {
            assertThat(r.status()).isEqualTo(JobExecutionStatus.SUCCEEDED);
            assertThat(r.businessDate()).isEqualTo(TODAY);
            assertThat(r.runNo()).isEqualTo(1);
        });
        assertThat(leases.releaseCalls).isEqualTo(1);
        assertThat(heartbeatCancelled).isTrue();
        assertThat(notified()).isFalse();
    }

    @Test
    @Tag("S-18-001/D-08014/1")
    void 起動後に日付が変わっても起動時の業務日付を使う() {
        clock.advance(Duration.ofHours(13).plusMinutes(59));
        onCorrelation = () -> clock.advance(Duration.ofMinutes(2));
        work = context -> {
            assertThat(context.businessDate()).isEqualTo(TODAY);
            return JobExecutionStatus.SUCCEEDED;
        };
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
        assertThat(runs.rows).singleElement().satisfies(r -> assertThat(r.businessDate()).isEqualTo(TODAY));
    }

    @Test
    @Tag("S-18-001/D-08009/1")
    void 定期起動で有効な実行権が他にあれば何もせず正常終了する() {
        leases.acquireResults.add(LeaseAcquisition.held());
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
        assertThat(runs.rows).isEmpty();
        assertThat(seen).isEmpty();
        assertThat(notified()).isFalse();
        assertThat(lines).anyMatch(l -> l.startsWith("INFO|") && l.contains("JOB_SKIPPED"));
    }

    @Test
    @Tag("S-18-001/D-08009/1")
    void 手動の再実行で実行権が他にあれば異常で通知する() {
        runs.add(JobId.J110, YESTERDAY, 1, JobExecutionStatus.RETRYABLE, null, 0);
        leases.acquireResults.add(LeaseAcquisition.held());
        assertThat(runner(JobId.J110).run(JobRequest.rerun(JobId.J110, YESTERDAY))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(notified()).isTrue();
        assertThat(seen).isEmpty();
    }

    @Test
    @Tag("S-18-001/D-08009/8")
    void 競合で決まらず他に実行権がなければ取り直して取得する() {
        leases.acquireResults.add(LeaseAcquisition.contended());
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
        assertThat(leases.acquireCalls).isEqualTo(2);
        assertThat(runs.rows).hasSize(1);
    }

    @Test
    @Tag("S-18-001/D-08009/8")
    void 競合で決まらず他の実行権が有効なら定期起動は見送る() {
        leases.acquireResults.add(LeaseAcquisition.contended());
        leases.heldByOther = true;
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
        assertThat(leases.acquireCalls).isEqualTo(1);
        assertThat(runs.rows).isEmpty();
    }

    @Test
    @Tag("S-18-001/D-08009/8")
    void 競合が続けば異常で終わり取得したとみなさない() {
        leases.acquireResults.add(LeaseAcquisition.contended());
        leases.acquireResults.add(LeaseAcquisition.contended());
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(runs.rows).isEmpty();
        assertThat(seen).isEmpty();
        assertThat(notified()).isTrue();
    }

    @Test
    @Tag("S-18-001/D-08009/8")
    void 実行権の取得でDBが失敗すれば処理を始めず異常で終わる() {
        leases.acquireError = new IllegalStateException("db down");
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(runs.rows).isEmpty();
        assertThat(seen).isEmpty();
        assertThat(notified()).isTrue();
    }

    @Test
    @Tag("S-18-001/D-08009/3")
    void 実行中に実行権を失えば新たな更新を始めず異常で終わる() {
        work = c -> {
            leases.valid = false;
            assertThatThrownBy(c::ensureActive).isInstanceOf(LeaseLostException.class);
            c.ensureActive();
            return JobExecutionStatus.SUCCEEDED;
        };
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(runs.rows).singleElement().extracting(r -> r.status()).isEqualTo(JobExecutionStatus.RUNNING);
        assertThat(notified()).isTrue();
        assertThat(heartbeatCancelled).isTrue();
    }

    @Test
    @Tag("S-18-001/D-08009/3")
    void 実行権を確認できないDB障害でも更新せず異常で終わる() {
        work = c -> {
            leases.validError = new IllegalStateException("db down");
            c.ensureActive();
            return JobExecutionStatus.SUCCEEDED;
        };
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(runs.rows).singleElement().extracting(r -> r.status()).isEqualTo(JobExecutionStatus.RUNNING);
    }

    @Test
    @Tag("S-18-001/D-08009/3")
    void 実行権の延長に失敗すると以後の更新をしない() {
        work = c -> {
            leases.extendResult = false;
            heartbeats.get(0).run();
            c.ensureActive();
            return JobExecutionStatus.SUCCEEDED;
        };
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(leases.extendCalls).isEqualTo(1);
    }

    @Test
    @Tag("S-18-001/D-08009/3")
    void 延長でDB障害になっても実行は続けて警告だけ出す() {
        work = c -> {
            leases.extendError = new IllegalStateException("db");
            heartbeats.get(0).run();
            c.ensureActive();
            return JobExecutionStatus.SUCCEEDED;
        };
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
        assertThat(lines).anyMatch(l -> l.startsWith("WARN|") && l.contains("JOB_LEASE_EXTEND_UNCONFIRMED"));
    }

    @Test
    @Tag("S-18-001/D-08013/1")
    void 終わりの状態が終了コードになり異常だけ通知する() {
        for (JobExecutionStatus status : List.of(JobExecutionStatus.NEEDS_CHECK, JobExecutionStatus.RETRYABLE,
            JobExecutionStatus.ABNORMAL)) {
            lines.clear();
            clearRuns();
            work = c -> status;
            JobExitCode code = runner(JobId.J110).run(JobRequest.scheduled(JobId.J110));
            assertThat(code).isEqualTo(JobExitCode.of(status));
            assertThat(notified()).isEqualTo(status == JobExecutionStatus.ABNORMAL);
            assertThat(runs.rows.get(0).status()).isEqualTo(status);
            assertThat(lines).anyMatch(l -> l.startsWith(status == JobExecutionStatus.ABNORMAL ? "ERROR|" : "WARN|"));
        }
    }

    @Test
    @Tag("S-18-001/D-08013/1")
    void 処理の例外は一時障害なら再実行可能その他は異常になり文言をログに出さない() {
        work = c -> {
            throw new TransientFailure("氏名 山田太郎");
        };
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.RETRYABLE);
        assertThat(runs.rows.get(0).status()).isEqualTo(JobExecutionStatus.RETRYABLE);
        assertThat(String.join("\n", lines)).contains("TransientFailure").doesNotContain("山田太郎");

        clearRuns();
        work = c -> {
            throw new UnsupportedOperationException("x");
        };
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(runs.rows.get(0).status()).isEqualTo(JobExecutionStatus.ABNORMAL);
        assertThat(notified()).isTrue();
    }

    @Test
    @Tag("S-18-001/D-08013/1")
    void 終わりの状態を返さない処理は異常にする() {
        work = c -> JobExecutionStatus.RUNNING;
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
        work = c -> null;
        clearRuns();
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
    }

    @Test
    @Tag("S-18-001/D-08014/2")
    void 手動の再実行は元の業務日付で実行回数を増やし再開点を引き継ぐ() {
        predecessorDone();
        runs.add(JobId.J160, YESTERDAY, 1, JobExecutionStatus.NEEDS_CHECK, "{\"next\":\"x\"}", 7);
        assertThat(runner(JobId.J160).run(JobRequest.rerun(JobId.J160, YESTERDAY))).isEqualTo(JobExitCode.NORMAL);
        JobContext ctx = seen.get(0);
        assertThat(ctx.businessDate()).isEqualTo(YESTERDAY);
        assertThat(ctx.runNo()).isEqualTo(2);
        assertThat(ctx.scheduled()).isFalse();
        assertThat(ctx.resumePoint()).contains("{\"next\":\"x\"}");
        assertThat(ctx.deletedCount()).isEqualTo(7);
        assertThat(ctx.jobId()).isEqualTo(JobId.J160);
    }

    @Test
    @Tag("S-18-001/D-08014/2")
    void 再実行の対象がないか正常終了済みなら異常で記録しない() {
        assertThat(runner(JobId.J110).run(JobRequest.rerun(JobId.J110, YESTERDAY))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(runs.rows).isEmpty();
        runs.add(JobId.J120, YESTERDAY, 1, JobExecutionStatus.SUCCEEDED, null, 0);
        assertThat(runner(JobId.J120).run(JobRequest.rerun(JobId.J120, YESTERDAY))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(runs.rows).hasSize(1);
        assertThat(leases.releaseCalls).isEqualTo(2);
    }

    @Test
    @Tag("REQ-23001")
    @Tag("S-23-001/D-08005/3")
    void J110は正常終了済みの同じ業務日付を再実行して帳票を作り直せる() {
        runs.add(JobId.J110, YESTERDAY, 1, JobExecutionStatus.SUCCEEDED, null, 0);

        assertThat(runner(JobId.J110).run(JobRequest.rerun(JobId.J110, YESTERDAY))).isEqualTo(JobExitCode.NORMAL);

        assertThat(seen).singleElement().satisfies(context -> {
            assertThat(context.businessDate()).isEqualTo(YESTERDAY);
            assertThat(context.runNo()).isEqualTo(2);
            assertThat(context.resumePoint()).isEmpty();
        });
        assertThat(runs.latest(JobId.J110, YESTERDAY).orElseThrow().status())
            .isEqualTo(JobExecutionStatus.SUCCEEDED);
    }

    @Test
    @Tag("S-18-001/D-08014/1")
    void 定期起動は前回の途中の実行を元の業務日付のまま引き継ぐ() {
        predecessorDone();
        runs.add(JobId.J160, YESTERDAY, 1, JobExecutionStatus.RUNNING, "{\"next\":\"x\"}", 3);
        assertThat(runner(JobId.J160).run(JobRequest.scheduled(JobId.J160))).isEqualTo(JobExitCode.NORMAL);
        assertThat(seen.get(0).businessDate()).isEqualTo(YESTERDAY);
        assertThat(seen.get(0).runNo()).isEqualTo(2);
        assertThat(seen.get(0).deletedCount()).isEqualTo(3);
        assertThat(runs.latest(JobId.J160, YESTERDAY).orElseThrow().runNo()).isEqualTo(2);
        assertThat(runs.rows).filteredOn(r -> r.jobId() == JobId.J160 && r.runNo() == 1).singleElement()
            .extracting(r -> r.status()).isEqualTo(JobExecutionStatus.RETRYABLE);
    }

    @Test
    @Tag("S-18-001/D-08014/1")
    void 定期起動は一時障害の実行も引き継ぐ() {
        predecessorDone();
        runs.add(JobId.J160, YESTERDAY, 1, JobExecutionStatus.RETRYABLE, "{\"next\":\"x\"}", 3);
        runner(JobId.J160).run(JobRequest.scheduled(JobId.J160));
        assertThat(seen.get(0).businessDate()).isEqualTo(YESTERDAY);
        assertThat(seen.get(0).resumePoint()).contains("{\"next\":\"x\"}");
    }

    @Test
    @Tag("S-18-001/D-08014/1")
    void 定期起動は新しい業務日付なら今日で最初から始める() {
        predecessorDone();
        runs.add(JobId.J160, YESTERDAY, 1, JobExecutionStatus.SUCCEEDED, "{\"next\":null}", 3);
        runner(JobId.J160).run(JobRequest.scheduled(JobId.J160));
        assertThat(seen.get(0).businessDate()).isEqualTo(TODAY);
        assertThat(seen.get(0).runNo()).isEqualTo(1);
        assertThat(seen.get(0).resumePoint()).isEmpty();
        assertThat(seen.get(0).deletedCount()).isZero();
    }

    @Test
    @Tag("S-18-001/D-08014/1")
    void 周期のないジョブは今日すでに正常終了していれば見送り要確認が残れば再実行を求める() {
        runs.add(JobId.J110, TODAY, 1, JobExecutionStatus.SUCCEEDED, null, 0);
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
        assertThat(seen).isEmpty();
        assertThat(runs.rows).hasSize(1);

        clearRuns();
        runs.add(JobId.J110, TODAY, 1, JobExecutionStatus.NEEDS_CHECK, null, 0);
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(seen).isEmpty();
    }

    @Test
    @Tag("S-18-001/D-08014/1")
    void 周期のあるジョブは今日すでに正常終了していても再び実行する() {
        runs.add(JobId.J140, TODAY, 1, JobExecutionStatus.SUCCEEDED, null, 0);
        assertThat(runner(JobId.J140).run(JobRequest.scheduled(JobId.J140))).isEqualTo(JobExitCode.NORMAL);
        assertThat(seen).hasSize(1);
        assertThat(seen.get(0).runNo()).isEqualTo(2);
        assertThat(seen.get(0).resumePoint()).isEmpty();
    }

    @Test
    @Tag("S-18-001/D-08007/1")
    void 前のジョブが同じ業務日付で終わっていなければ始めず記録もしない() {
        assertThat(runner(JobId.J120).run(JobRequest.scheduled(JobId.J120))).isEqualTo(JobExitCode.RETRYABLE);
        assertThat(runs.rows).isEmpty();
        assertThat(seen).isEmpty();
        assertThat(notified()).isFalse();
        assertThat(lines).anyMatch(l -> l.startsWith("WARN|") && l.contains("PREDECESSOR_NOT_SUCCEEDED"));
        assertThat(leases.releaseCalls).isEqualTo(1);

        runs.add(JobId.J110, YESTERDAY, 1, JobExecutionStatus.SUCCEEDED, null, 0);
        assertThat(runner(JobId.J120).run(JobRequest.scheduled(JobId.J120))).isEqualTo(JobExitCode.RETRYABLE);

        runs.add(JobId.J110, TODAY, 1, JobExecutionStatus.SUCCEEDED, null, 0);
        assertThat(runner(JobId.J120).run(JobRequest.scheduled(JobId.J120))).isEqualTo(JobExitCode.NORMAL);
    }

    @Test
    void 解放に失敗しても結果は変わらない() {
        leases.releaseError = new IllegalStateException("db");
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
    }

    @Test
    void 登録のないジョブと重複登録は拒否する() {
        assertThat(runner(JobId.J110).run(JobRequest.scheduled(JobId.J120))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(leases.acquireCalls).isZero();
        JobBody a = new JobBody() {
            public JobId jobId() {
                return JobId.J110;
            }

            public JobExecutionStatus run(JobContext c) {
                return JobExecutionStatus.SUCCEEDED;
            }
        };
        assertThatThrownBy(() -> new JobRunner(leases, runs, tx, clock, new AppLogger((l, s) -> { }, clock),
            LeasePolicy.STANDARD, (p, t) -> () -> { }, e -> false, () -> "o", () -> "c", List.of(a, a)))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void トランザクション内からは起動できない() {
        JobRunner runner = runner(JobId.J110);
        assertThatThrownBy(() -> tx.required(() -> runner.run(JobRequest.scheduled(JobId.J110))))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 起動の指定の読み取り() {
        assertThat(JobRequest.parse("J160", null)).isEqualTo(JobRequest.scheduled(JobId.J160));
        assertThat(JobRequest.parse("J160", " ")).isEqualTo(JobRequest.scheduled(JobId.J160));
        assertThat(JobRequest.parse("J160", "2026-12-06")).isEqualTo(JobRequest.rerun(JobId.J160, YESTERDAY));
        assertThatThrownBy(() -> JobRequest.parse(null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JobRequest.parse(" ", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JobRequest.parse("J999", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JobRequest.parse("J160", "12/06")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JobRequest(JobId.J160, JobRequest.Trigger.MANUAL_RERUN, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JobRequest(JobId.J160, JobRequest.Trigger.SCHEDULED, TODAY))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JobRequest(null, JobRequest.Trigger.SCHEDULED, null))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 実行権と期間の不正は拒否する() {
        assertThatThrownBy(() -> new JobLease(JobId.J110, " ", 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JobLease(null, "o", 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LeasePolicy(Duration.ofMinutes(1), Duration.ofMinutes(1)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LeasePolicy(Duration.ZERO, Duration.ofSeconds(1)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LeasePolicy(Duration.ofMinutes(5), Duration.ofSeconds(-1)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LeaseAcquisition(LeaseAcquisition.Outcome.ACQUIRED, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JobExitCode.of(JobExecutionStatus.RUNNING))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(JobId.J120.predecessor()).contains(JobId.J110);
        assertThat(JobId.J110.predecessor()).isEmpty();
        assertThat(JobId.J160.predecessor()).contains(JobId.J150);
    }
}
