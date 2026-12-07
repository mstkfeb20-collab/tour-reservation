package com.example.application.job;

import com.example.domain.code.JobExecutionStatus;
import com.example.domain.job.JobId;
import com.example.domain.job.JobLease;
import com.example.domain.job.LeaseAcquisition;
import com.example.domain.job.LeaseLostException;
import com.example.domain.job.LeaseStore;
import com.example.domain.job.RunRecord;
import com.example.domain.job.RunStore;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** JobRunner のテスト用の実行権・実行記録（メモリ上）。 */
final class JobFakes {

    private JobFakes() {
    }

    static final class Leases implements LeaseStore {
        final List<LeaseAcquisition> acquireResults = new ArrayList<>();
        RuntimeException acquireError;
        boolean heldByOther;
        boolean valid = true;
        boolean extendResult = true;
        RuntimeException extendError;
        RuntimeException validError;
        int acquireCalls;
        int extendCalls;
        int releaseCalls;
        RuntimeException releaseError;

        @Override
        public LeaseAcquisition acquire(JobId jobId, String owner, Duration term, String actor) {
            acquireCalls++;
            if (acquireError != null) {
                throw acquireError;
            }
            if (!acquireResults.isEmpty()) {
                return acquireResults.remove(0);
            }
            return LeaseAcquisition.acquired(new JobLease(jobId, owner, 1));
        }

        @Override
        public boolean extend(JobLease lease, Duration term, String actor) {
            extendCalls++;
            if (extendError != null) {
                throw extendError;
            }
            return extendResult;
        }

        @Override
        public boolean release(JobLease lease, String actor) {
            releaseCalls++;
            if (releaseError != null) {
                throw releaseError;
            }
            return true;
        }

        @Override
        public boolean isHeldByOther(JobId jobId) {
            return heldByOther;
        }

        @Override
        public void requireValid(JobLease lease) {
            if (validError != null) {
                throw validError;
            }
            if (!valid) {
                throw new LeaseLostException(lease);
            }
        }
    }

    static final class Runs implements RunStore {
        final List<RunRecord> rows = new ArrayList<>();
        long seq;

        RunRecord add(JobId job, LocalDate date, int runNo, JobExecutionStatus status, String resume, int deleted) {
            RunRecord r = new RunRecord(++seq, job, date, runNo, status, resume, deleted);
            rows.add(r);
            return r;
        }

        private void replace(long id, java.util.function.UnaryOperator<RunRecord> change) {
            rows.replaceAll(r -> r.id() == id ? change.apply(r) : r);
        }

        RunRecord get(long id) {
            return rows.stream().filter(r -> r.id() == id).findFirst().orElseThrow();
        }

        @Override
        public Optional<RunRecord> latest(JobId jobId, LocalDate businessDate) {
            return rows.stream().filter(r -> r.jobId() == jobId && r.businessDate().equals(businessDate))
                .max(Comparator.comparingInt(RunRecord::runNo));
        }

        @Override
        public Optional<RunRecord> latestResumable(JobId jobId) {
            return rows.stream().filter(r -> r.jobId() == jobId)
                .filter(r -> r.status() == JobExecutionStatus.RUNNING || r.status() == JobExecutionStatus.RETRYABLE)
                .filter(r -> latest(jobId, r.businessDate()).orElseThrow().runNo() == r.runNo())
                .max(Comparator.comparing(RunRecord::businessDate));
        }

        @Override
        public boolean hasSucceeded(JobId jobId, LocalDate businessDate) {
            return rows.stream().anyMatch(r -> r.jobId() == jobId && r.businessDate().equals(businessDate)
                && r.status() == JobExecutionStatus.SUCCEEDED);
        }

        @Override
        public RunRecord start(JobId jobId, LocalDate businessDate, int runNo, String resumePoint, int deletedCount,
                               String actor) {
            return add(jobId, businessDate, runNo, JobExecutionStatus.RUNNING, resumePoint, deletedCount);
        }

        @Override
        public void markTakenOver(long id, String actor) {
            replace(id, r -> new RunRecord(r.id(), r.jobId(), r.businessDate(), r.runNo(),
                JobExecutionStatus.RETRYABLE, r.resumePoint(), r.deletedCount()));
        }

        @Override
        public void saveProgress(long id, String resumePoint, int deletedCount, String actor) {
            replace(id, r -> new RunRecord(r.id(), r.jobId(), r.businessDate(), r.runNo(), r.status(), resumePoint,
                deletedCount));
        }

        @Override
        public void finish(long id, JobExecutionStatus status, String actor) {
            replace(id, r -> new RunRecord(r.id(), r.jobId(), r.businessDate(), r.runNo(), status, r.resumePoint(),
                r.deletedCount()));
        }
    }
}
