package com.example.application.job;

import com.example.domain.code.JobExecutionStatus;
import com.example.domain.job.JobId;
import com.example.domain.job.PurgeTarget;
import com.example.domain.time.BusinessTime;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * J160 保持期間切れの削除の共通の仕組み（S-23-006・S-22-014）。何を削除するかは {@link PurgeTarget} が決め、
 * ここでは 1,000件単位の削除・件数・再開点を同じ commit にし、07:00で切り上げて翌月に続ける（S-11-001/D-12005）。
 * 削除した行は残らないので、再実行しても削除済み分を数え直さない。
 */
public final class RetentionPurgeJob implements JobBody {

    static final int UNIT = 1000;
    static final LocalTime DEADLINE = LocalTime.of(7, 0);
    private static final Pattern NAME = Pattern.compile("[a-z0-9_]+");
    private static final Pattern NEXT = Pattern.compile("\"next\"\\s*:\\s*\"([a-z0-9_]+)\"");
    private static final String DONE = "{\"next\":null}";

    private final List<PurgeTarget> targets;
    private final Clock clock;

    public RetentionPurgeJob(List<PurgeTarget> targets, Clock clock) {
        Set<String> names = new HashSet<>();
        for (PurgeTarget target : targets) {
            if (!NAME.matcher(target.name()).matches() || !names.add(target.name())) {
                throw new IllegalArgumentException("削除対象の名前は英小文字・数字・下線で、重ならないようにしてください");
            }
        }
        this.targets = List.copyOf(targets);
        this.clock = clock;
    }

    @Override
    public JobId jobId() {
        return JobId.J160;
    }

    @Override
    public JobExecutionStatus run(JobContext context) {
        Instant asOf = clock.instant();
        Instant deadline = context.scheduled() ? BusinessTime.today(clock).atTime(DEADLINE)
            .atZone(BusinessTime.JST).toInstant() : null;
        int total = context.deletedCount();
        for (int i = startIndex(context); i < targets.size(); i++) {
            PurgeTarget target = targets.get(i);
            int deleted;
            do {
                context.ensureActive();
                if (deadline != null && !clock.instant().isBefore(deadline)) {
                    context.checkpoint(resumeAt(target), total);
                    return JobExecutionStatus.RETRYABLE;
                }
                int base = total;
                deleted = context.inTransaction(() -> {
                    int n = target.purge(asOf, UNIT);
                    context.saveProgress(resumeAt(target), base + n);
                    return n;
                });
                total += deleted;
            } while (deleted == UNIT);
        }
        context.checkpoint(DONE, total);
        return JobExecutionStatus.SUCCEEDED;
    }

    private int startIndex(JobContext context) {
        String next = context.resumePoint().map(RetentionPurgeJob::nextTarget).orElse(null);
        if (next == null) {
            return 0;
        }
        for (int i = 0; i < targets.size(); i++) {
            if (targets.get(i).name().equals(next)) {
                return i;
            }
        }
        throw new IllegalStateException("再開点の削除対象が登録されていません: " + next);
    }

    private static String nextTarget(String resumePoint) {
        Matcher m = NEXT.matcher(resumePoint);
        return m.find() ? m.group(1) : null;
    }

    private static String resumeAt(PurgeTarget target) {
        return "{\"next\":\"" + target.name() + "\"}";
    }
}
