package com.example.application.job;

import com.example.application.log.AppLogger;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.code.JobExecutionStatus;
import com.example.domain.job.JobExitCode;
import com.example.domain.job.JobId;
import com.example.domain.job.JobLease;
import com.example.domain.job.LeaseAcquisition;
import com.example.domain.job.LeaseLostException;
import com.example.domain.job.LeaseStore;
import com.example.domain.job.RunRecord;
import com.example.domain.job.RunStore;
import com.example.domain.log.LogLevel;
import com.example.domain.log.MonitoredEvent;
import com.example.domain.time.BusinessTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * ジョブの起動（S-18-001）。実行権（多重起動の防止）→ 実行記録（業務日付・再開点・再実行）→ 業務処理 →
 * 実行記録の終了 → 実行権の解放 の順で進め、終了コードを返す。トランザクションの外から呼ぶ。
 */
public final class JobRunner {

    private static final String ACTOR_PREFIX = "job:";
    private static final int ACQUIRE_ATTEMPTS = 2;

    private final LeaseStore leases;
    private final RunStore runs;
    private final TransactionBoundary tx;
    private final Clock clock;
    private final AppLogger log;
    private final LeasePolicy policy;
    private final HeartbeatScheduler scheduler;
    private final Predicate<Throwable> retryable;
    private final Supplier<String> ownerIds;
    private final Supplier<String> correlationIds;
    private final Map<JobId, JobBody> bodies = new EnumMap<>(JobId.class);

    public JobRunner(LeaseStore leases, RunStore runs, TransactionBoundary tx, Clock clock, AppLogger log,
                     LeasePolicy policy, HeartbeatScheduler scheduler, Predicate<Throwable> retryable,
                     Supplier<String> ownerIds, Supplier<String> correlationIds, List<JobBody> jobBodies) {
        this.leases = leases;
        this.runs = runs;
        this.tx = tx;
        this.clock = clock;
        this.log = log;
        this.policy = policy;
        this.scheduler = scheduler;
        this.retryable = retryable;
        this.ownerIds = ownerIds;
        this.correlationIds = correlationIds;
        for (JobBody body : jobBodies) {
            if (bodies.put(body.jobId(), body) != null) {
                throw new IllegalArgumentException("同じジョブの処理が2つ登録されています: " + body.jobId());
            }
        }
    }

    public JobExitCode run(JobRequest request) {
        tx.requireNoTransaction();
        Instant started = clock.instant();
        String correlationId = correlationIds.get();
        JobId job = request.jobId();
        Reporter report = new Reporter(correlationId, job, started);
        JobBody body = bodies.get(job);
        if (body == null) {
            return report.abnormal(null, "BODY_NOT_REGISTERED");
        }
        LeaseAcquisition acquisition;
        try {
            acquisition = acquire(job);
        } catch (RuntimeException e) {
            return report.abnormal(null, "LEASE_UNCONFIRMED");
        }
        return switch (acquisition.outcome()) {
            case ACQUIRED -> runWithLease(request, body, acquisition.lease(), report, started);
            case HELD -> request.trigger() == JobRequest.Trigger.SCHEDULED
                ? report.skipped(null, "LEASE_HELD")
                : report.abnormal(request.rerunBusinessDate(), "LEASE_HELD_ON_RERUN");
            case CONTENDED -> report.abnormal(request.rerunBusinessDate(), "LEASE_NOT_ACQUIRABLE");
        };
    }

    /** 競合で決められなければ、有効な他の実行権が残っているかを確かめ、なければ1回だけ取り直す（S-18-001/D-08009/8）。 */
    private LeaseAcquisition acquire(JobId job) {
        String owner = ownerIds.get();
        LeaseAcquisition last = null;
        for (int attempt = 0; attempt < ACQUIRE_ATTEMPTS; attempt++) {
            last = leases.acquire(job, owner, policy.term(), ACTOR_PREFIX + job);
            if (last.outcome() != LeaseAcquisition.Outcome.CONTENDED) {
                return last;
            }
            if (leases.isHeldByOther(job)) {
                return LeaseAcquisition.held();
            }
        }
        return last;
    }

    private JobExitCode runWithLease(JobRequest request, JobBody body, JobLease lease, Reporter report,
                                    Instant started) {
        String actor = ACTOR_PREFIX + request.jobId();
        LeaseGuard guard = new LeaseGuard(leases, tx, lease);
        Begin begin;
        try {
            begin = guard.run(() -> begin(request, actor, started.atZone(BusinessTime.JST).toLocalDate()));
        } catch (LeaseLostException | LeaseUnconfirmedException e) {
            return report.stopped(request.rerunBusinessDate(), e);
        }
        if (begin.refusal() != null) {
            releaseQuietly(lease, actor);
            return begin.refusalCode() == JobExitCode.NORMAL ? report.skipped(begin.date(), begin.refusal())
                : report.refused(begin.date(), begin.refusal(), begin.refusalCode());
        }
        RunRecord run = begin.run();
        RunningJob context = new RunningJob(request, run, guard, actor, lease);
        JobExecutionStatus status;
        HeartbeatScheduler.Cancellable heartbeat = scheduler.every(policy.heartbeat(), context::heartbeat);
        try {
            status = body.run(context);
            if (status == null || status == JobExecutionStatus.RUNNING) {
                throw new IllegalStateException("ジョブの処理が終わりの状態を返していません");
            }
        } catch (LeaseLostException | LeaseUnconfirmedException e) {
            return report.stopped(run.businessDate(), e);
        } catch (RuntimeException e) {
            // 例外の文言には個人情報が入り得るので、ログには型だけを出す（S-13-001/D-10009）
            report.failure(run, e);
            status = retryable.test(e) ? JobExecutionStatus.RETRYABLE : JobExecutionStatus.ABNORMAL;
        } finally {
            heartbeat.cancel();
        }
        JobExecutionStatus finalStatus = status;
        try {
            guard.run(() -> {
                runs.finish(run.id(), finalStatus, actor);
                return null;
            });
        } catch (LeaseLostException | LeaseUnconfirmedException e) {
            return report.stopped(run.businessDate(), e);
        }
        releaseQuietly(lease, actor);
        return report.finished(run, finalStatus);
    }

    private void releaseQuietly(JobLease lease, String actor) {
        try {
            leases.release(lease, actor);
        } catch (RuntimeException e) {
            // 解放できなくても期限で切れる。取得し直す側が引き継ぐ
        }
    }

    /** 実行権を持った tx の中で、今回の実行（業務日付・実行回数・引き継ぐ再開点）を決めて記録する（S-18-001/D-08014/2）。 */
    private Begin begin(JobRequest request, String actor, LocalDate startDate) {
        JobId job = request.jobId();
        boolean rerun = request.trigger() == JobRequest.Trigger.MANUAL_RERUN;
        LocalDate date;
        Optional<RunRecord> latest;
        if (rerun) {
            date = request.rerunBusinessDate();
            latest = runs.latest(job, date);
            if (latest.isEmpty()) {
                return Begin.refuse(date, "RERUN_TARGET_NOT_FOUND", JobExitCode.ABNORMAL);
            }
            if (latest.get().status() == JobExecutionStatus.SUCCEEDED && !job.manualRerunAfterSuccess()) {
                return Begin.refuse(date, "RERUN_ALREADY_SUCCEEDED", JobExitCode.ABNORMAL);
            }
        } else {
            latest = runs.latestResumable(job);
            if (latest.isPresent()) {
                date = latest.get().businessDate();
            } else {
                date = startDate;
                latest = runs.latest(job, date);
                if (!job.periodic() && latest.isPresent()) {
                    return latest.get().status() == JobExecutionStatus.SUCCEEDED
                        ? Begin.refuse(date, "ALREADY_SUCCEEDED", JobExitCode.NORMAL)
                        : Begin.refuse(date, "RERUN_REQUIRED", JobExitCode.ABNORMAL);
                }
            }
        }
        Optional<JobId> predecessor = job.predecessor();
        if (predecessor.isPresent() && !runs.hasSucceeded(predecessor.get(), date)) {
            return Begin.refuse(date, "PREDECESSOR_NOT_SUCCEEDED", JobExitCode.RETRYABLE);
        }
        boolean carry = rerun || latest.filter(r -> r.status() == JobExecutionStatus.RUNNING
            || r.status() == JobExecutionStatus.RETRYABLE).isPresent();
        if (latest.isPresent() && latest.get().status() == JobExecutionStatus.RUNNING) {
            runs.markTakenOver(latest.get().id(), actor);
        }
        int runNo = latest.map(r -> r.runNo() + 1).orElse(1);
        String resume = carry ? latest.get().resumePoint() : null;
        int deleted = carry ? latest.get().deletedCount() : 0;
        return Begin.started(runs.start(job, date, runNo, resume, deleted, actor));
    }

    private record Begin(RunRecord run, LocalDate date, String refusal, JobExitCode refusalCode) {

        static Begin started(RunRecord run) {
            return new Begin(run, run.businessDate(), null, null);
        }

        static Begin refuse(LocalDate date, String reason, JobExitCode code) {
            return new Begin(null, date, reason, code);
        }
    }

    private final class RunningJob implements JobContext {

        private final JobRequest request;
        private final RunRecord run;
        private final LeaseGuard guard;
        private final String actor;
        private final JobLease lease;

        RunningJob(JobRequest request, RunRecord run, LeaseGuard guard, String actor, JobLease lease) {
            this.request = request;
            this.run = run;
            this.guard = guard;
            this.actor = actor;
            this.lease = lease;
        }

        @Override
        public JobId jobId() {
            return run.jobId();
        }

        @Override
        public LocalDate businessDate() {
            return run.businessDate();
        }

        @Override
        public int runNo() {
            return run.runNo();
        }

        @Override
        public boolean scheduled() {
            return request.trigger() == JobRequest.Trigger.SCHEDULED;
        }

        @Override
        public Optional<String> resumePoint() {
            return Optional.ofNullable(run.resumePoint());
        }

        @Override
        public int deletedCount() {
            return run.deletedCount();
        }

        @Override
        public void ensureActive() {
            guard.run(() -> null);
        }

        @Override
        public <T> T inTransaction(Supplier<T> work) {
            return guard.run(work);
        }

        @Override
        public void saveProgress(String resumePoint, int deletedCount) {
            tx.requireTransaction();
            runs.saveProgress(run.id(), resumePoint, deletedCount, actor);
        }

        /** 延長できなかった（所有者・世代の不一致か期限切れ）実行は、以後の更新を始めない。DB障害は確認できないだけなので次の確認に任せる。 */
        void heartbeat() {
            try {
                if (!leases.extend(lease, policy.term(), actor)) {
                    guard.markLost();
                }
            } catch (RuntimeException e) {
                log.log(LogLevel.WARN, "JOB_LEASE_EXTEND_UNCONFIRMED", "-", run.jobId().name(),
                    "businessDate=" + run.businessDate(), Duration.ZERO);
            }
        }
    }

    /** ジョブの経過を共通ロガーに出す。要運用対応の異常だけ、監視対象のイベント（ジョブ異常）にする（S-18-001/D-08009/8）。 */
    private final class Reporter {

        private final String correlationId;
        private final JobId job;
        private final Instant started;

        Reporter(String correlationId, JobId job, Instant started) {
            this.correlationId = correlationId;
            this.job = job;
            this.started = started;
        }

        private Duration elapsed() {
            return Duration.between(started, clock.instant());
        }

        private String detail(LocalDate date, String reason) {
            return "businessDate=" + (date == null ? "-" : date) + ",reason=" + reason;
        }

        JobExitCode skipped(LocalDate date, String reason) {
            log.log(LogLevel.INFO, "JOB_SKIPPED", correlationId, job.name(), detail(date, reason) + ",exitCode=0",
                elapsed());
            return JobExitCode.NORMAL;
        }

        JobExitCode refused(LocalDate date, String reason, JobExitCode code) {
            if (code == JobExitCode.ABNORMAL) {
                return abnormal(date, reason);
            }
            log.log(LogLevel.WARN, "JOB_NOT_STARTED", correlationId, job.name(),
                detail(date, reason) + ",exitCode=" + code.value(), elapsed());
            return code;
        }

        JobExitCode abnormal(LocalDate date, String reason) {
            log.monitored(MonitoredEvent.JOB_ABNORMAL, correlationId, job.name(),
                detail(date, reason) + ",exitCode=3", elapsed());
            return JobExitCode.ABNORMAL;
        }

        JobExitCode stopped(LocalDate date, RuntimeException cause) {
            return abnormal(date, cause instanceof LeaseLostException ? "LEASE_LOST" : "LEASE_UNCONFIRMED");
        }

        void failure(RunRecord run, RuntimeException e) {
            log.log(LogLevel.ERROR, "JOB_FAILED", correlationId, job.name(),
                "businessDate=" + run.businessDate() + ",runNo=" + run.runNo() + ",error=" + e.getClass().getSimpleName(),
                elapsed());
        }

        JobExitCode finished(RunRecord run, JobExecutionStatus status) {
            JobExitCode code = JobExitCode.of(status);
            String result = "businessDate=" + run.businessDate() + ",runNo=" + run.runNo() + ",status=" + status
                + ",exitCode=" + code.value();
            if (code == JobExitCode.ABNORMAL) {
                log.monitored(MonitoredEvent.JOB_ABNORMAL, correlationId, job.name(), result, elapsed());
            } else {
                log.log(code == JobExitCode.NORMAL ? LogLevel.INFO : LogLevel.WARN, "JOB_FINISHED", correlationId,
                    job.name(), result, elapsed());
            }
            return code;
        }
    }
}
