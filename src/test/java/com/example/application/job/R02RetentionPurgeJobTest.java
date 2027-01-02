package com.example.application.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.application.FakeTransactionBoundary;
import com.example.application.MutableClock;
import com.example.application.log.AppLogger;
import com.example.domain.code.JobExecutionStatus;
import com.example.domain.job.FilePurgeTarget;
import com.example.domain.job.JobExitCode;
import com.example.domain.job.JobId;
import com.example.infrastructure.report.R02FilePurgeTarget;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("REQ-22014")
@DisplayName("REQ-22014 R-02の保持期間切れ削除")
class R02RetentionPurgeJobTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 7);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-06T21:00:00Z"), ZoneOffset.UTC);
    private static final String PREFIX = "R-02_入金不一致リスト_";
    @TempDir Path directory;
    private final JobFakes.Leases leases = new JobFakes.Leases();
    private final JobFakes.Runs runs = new JobFakes.Runs();
    private final FakeTransactionBoundary tx = new FakeTransactionBoundary();
    private final List<String> logs = new ArrayList<>();

    private JobExitCode run(FilePurgeTarget target, JobRequest request) {
        return run(target, request, CLOCK);
    }

    private JobExitCode run(FilePurgeTarget target, JobRequest request, Clock clock) {
        JobRunner runner = new JobRunner(leases, runs, tx, clock, new AppLogger((l, s) -> logs.add(s), clock),
            LeasePolicy.STANDARD, (p, t) -> () -> { }, e -> false, () -> "o", () -> "c",
            List.of(new RetentionPurgeJob(List.of(), clock, target)));
        return runner.run(request);
    }

    private void predecessorDone() {
        runs.add(JobId.J150, TODAY, 1, JobExecutionStatus.SUCCEEDED, null, 0);
    }

    private Path report(String date, String timestamp) throws Exception {
        return Files.writeString(directory.resolve(PREFIX + date + "_" + timestamp + ".csv"), "report");
    }

    @Test
    @Tag("REQ-23006")
    @Tag("S-26-014/D-15001/17")
    @DisplayName("90日を過ぎた業務日付の全版だけをJ160で消す")
    void deletesOnlyExpiredVersions() throws Exception {
        predecessorDone();
        Path first = report("20260907", "20261206090000");
        Path second = report("20260907", "20261206100000");
        Path boundary = report("20260908", "20260908100000");
        Path recent = report("20261207", "20261207100000");
        Path archive = Files.writeString(directory.resolve("archive.csv"), "archive");
        Path archiveDirectory = Files.createDirectory(directory.resolve("archive"));
        Path archivedReport = Files.writeString(
            archiveDirectory.resolve(PREFIX + "20260907_20261206090000.csv"), "archived report");
        Path invalid = Files.writeString(directory.resolve(PREFIX + "20260230_20261206100000.csv"), "invalid");
        Path subdirectory = Files.createDirectory(directory.resolve(PREFIX + "20260907_20261206110000.csv"));
        Path link = Files.createSymbolicLink(directory.resolve(PREFIX + "20260907_20261206120000.csv"), archive);

        assertThat(run(new R02FilePurgeTarget(directory, 90), JobRequest.scheduled(JobId.J160)))
            .isEqualTo(JobExitCode.NORMAL);

        assertThat(first).doesNotExist();
        assertThat(second).doesNotExist();
        assertThat(boundary).exists();
        assertThat(recent).exists();
        assertThat(archive).hasContent("archive");
        assertThat(archivedReport).hasContent("archived report");
        assertThat(invalid).exists();
        assertThat(subdirectory).isDirectory();
        assertThat(Files.isSymbolicLink(link)).isTrue();
        assertThat(runs.latest(JobId.J160, TODAY).orElseThrow().deletedCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("削除後の中断は再開点から再試行し削除件数を一度だけ記録する")
    void resumesAfterDeletionBeforeProgressIsRecorded() throws Exception {
        predecessorDone();
        Path old = report("20260907", "20261206090000");
        FilePurgeTarget actual = new R02FilePurgeTarget(directory, 90);
        FilePurgeTarget interrupted = new FilePurgeTarget() {
            public String name() {
                return actual.name();
            }

            public List<String> expired(Instant asOf, int limit) {
                return actual.expired(asOf, limit);
            }

            public boolean delete(String file, Instant asOf) {
                actual.delete(file, asOf);
                throw new IllegalStateException("interrupted");
            }
        };
        assertThat(run(interrupted, JobRequest.scheduled(JobId.J160))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(old).doesNotExist();
        assertThat(runs.latest(JobId.J160, TODAY).orElseThrow().deletedCount()).isZero();

        assertThat(run(actual, JobRequest.rerun(JobId.J160, TODAY))).as("ログ: %s", logs).isEqualTo(JobExitCode.NORMAL);
        assertThat(runs.latest(JobId.J160, TODAY).orElseThrow().deletedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("再開前に保持期間が延びたファイルは削除しない")
    void rechecksChangedRetentionBeforeDeletingPendingFile() throws Exception {
        predecessorDone();
        Path old = report("20260907", "20261206090000");
        FilePurgeTarget actual = new R02FilePurgeTarget(directory, 90);
        FilePurgeTarget interrupted = new FilePurgeTarget() {
            public String name() {
                return actual.name();
            }

            public List<String> expired(Instant asOf, int limit) {
                return actual.expired(asOf, limit);
            }

            public boolean delete(String file, Instant asOf) {
                throw new IllegalStateException("interrupted");
            }
        };
        assertThat(run(interrupted, JobRequest.scheduled(JobId.J160))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(run(new R02FilePurgeTarget(directory, 100), JobRequest.rerun(JobId.J160, TODAY)))
            .isEqualTo(JobExitCode.NORMAL);
        assertThat(old).exists();
        assertThat(runs.latest(JobId.J160, TODAY).orElseThrow().deletedCount()).isZero();
    }

    @Test
    @DisplayName("設定日数を使い共有先がなければ異常終了する")
    void usesConfiguredRetentionAndFailsWhenDirectoryIsMissing() throws Exception {
        predecessorDone();
        Path old = report("20261204", "20261206090000");
        Path boundary = report("20261205", "20261206090000");
        assertThat(run(new R02FilePurgeTarget(directory, 2), JobRequest.scheduled(JobId.J160)))
            .isEqualTo(JobExitCode.NORMAL);
        assertThat(old).doesNotExist();
        assertThat(boundary).exists();
        assertThatThrownBy(() -> new R02FilePurgeTarget(directory, 0))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new R02FilePurgeTarget(directory.resolve("missing"), 2)
            .delete("20261204_20261206090000", CLOCK.instant())).isInstanceOf(java.io.UncheckedIOException.class);
    }

    @Test
    @DisplayName("共有の保存先がない場合は作らずにJ160を異常終了する")
    void missingDirectoryFailsJob() {
        predecessorDone();
        Path missing = directory.resolve("missing");
        assertThat(run(new R02FilePurgeTarget(missing, 90), JobRequest.scheduled(JobId.J160)))
            .isEqualTo(JobExitCode.ABNORMAL);
        assertThat(missing).doesNotExist();
    }

    @Test
    @Tag("REQ-23006")
    @DisplayName("削除中に07時になれば残りを記録し次の実行で続ける")
    void resumesRemainingFilesAfterDeadline() throws Exception {
        predecessorDone();
        report("20260907", "20261206090000");
        report("20260907", "20261206100000");
        MutableClock clock = new MutableClock(Instant.parse("2026-12-06T21:59:59Z"));
        FilePurgeTarget actual = new R02FilePurgeTarget(directory, 90);
        FilePurgeTarget slow = new FilePurgeTarget() {
            public String name() {
                return actual.name();
            }

            public List<String> expired(Instant asOf, int limit) {
                return actual.expired(asOf, limit);
            }

            public boolean delete(String file, Instant asOf) {
                boolean deleted = actual.delete(file, asOf);
                clock.advance(Duration.ofSeconds(1));
                return deleted;
            }
        };
        assertThat(run(slow, JobRequest.scheduled(JobId.J160), clock)).isEqualTo(JobExitCode.RETRYABLE);
        assertThat(runs.latest(JobId.J160, TODAY).orElseThrow().deletedCount()).isEqualTo(1);
        assertThat(run(actual, JobRequest.rerun(JobId.J160, TODAY), clock)).isEqualTo(JobExitCode.NORMAL);
        assertThat(runs.latest(JobId.J160, TODAY).orElseThrow().deletedCount()).isEqualTo(2);
    }
}
