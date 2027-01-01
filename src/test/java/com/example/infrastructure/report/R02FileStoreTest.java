package com.example.infrastructure.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("REQ-22009")
@DisplayName("REQ-22009 R-02の保存")
class R02FileStoreTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-03-01T03:04:05Z"), ZoneOffset.UTC);
    @TempDir Path tempDir;

    @Test
    @DisplayName("注入された時刻と設定された権限で保存する")
    void usesConfiguredClockAndPermissions() throws Exception {
        R02FileStore store = new R02FileStore(tempDir, CLOCK, "r--r-----");
        store.write(LocalDate.of(2027, 3, 1), List.of(), () -> { });

        Path report = tempDir.resolve("R-02_入金不一致リスト_20270301_20270301120405.csv");
        assertThat(report).exists();
        assertThat(Files.getPosixFilePermissions(report)).isEqualTo(PosixFilePermissions.fromString("r--r-----"));
    }

    @Test
    @DisplayName("予約担当が読めない権限や他の人が読める権限を拒否する")
    void rejectsUnsafePermissions() {
        assertThatThrownBy(() -> new R02FileStore(tempDir, CLOCK, "rw-------"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new R02FileStore(tempDir, CLOCK, "rw-r--r--"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("時計が戻ったときは古い時刻の版を出さず前の版を残す")
    void rejectsClockRollbackWithoutPublishingAnOlderVersion() throws Exception {
        LocalDate businessDate = LocalDate.of(2027, 3, 1);
        R02FileStore store = new R02FileStore(tempDir, CLOCK, "rw-r-----");
        store.write(businessDate, List.of(), () -> { });
        Clock earlier = Clock.fixed(Instant.parse("2027-03-01T02:04:05Z"), ZoneOffset.UTC);

        assertThatThrownBy(() -> new R02FileStore(tempDir, earlier, "rw-r-----")
            .write(businessDate, List.of(), () -> { }))
            .isInstanceOf(IllegalStateException.class);
        try (var files = Files.list(tempDir)) {
            assertThat(files.map(path -> path.getFileName().toString()).toList())
                .containsExactly("R-02_入金不一致リスト_20270301_20270301120405.csv");
        }
    }

    @Test
    @DisplayName("別の業務日付の版は作成日時の判定に影響しない")
    void ignoresVersionsOfOtherBusinessDates() throws Exception {
        R02FileStore store = new R02FileStore(tempDir, CLOCK, "rw-r-----");
        store.write(LocalDate.of(2027, 3, 1), List.of(), () -> { });
        Clock earlier = Clock.fixed(Instant.parse("2027-03-01T02:04:05Z"), ZoneOffset.UTC);

        new R02FileStore(tempDir, earlier, "rw-r-----")
            .write(LocalDate.of(2027, 2, 28), List.of(), () -> { });

        assertThat(tempDir.resolve("R-02_入金不一致リスト_20270228_20270301110405.csv")).exists();
    }

    @Test
    @DisplayName("版を調べた後に実行権を失っていれば出力しない")
    void checksLeaseAgainBeforePublishing() throws Exception {
        R02FileStore store = new R02FileStore(tempDir, CLOCK, "rw-r-----");
        AtomicInteger checks = new AtomicInteger();
        assertThatThrownBy(() -> store.write(LocalDate.of(2027, 3, 1), List.of(), () -> {
            if (checks.incrementAndGet() == 2) {
                throw new IllegalStateException("実行権喪失");
            }
        })).isInstanceOf(IllegalStateException.class);
        try (var files = Files.list(tempDir)) {
            assertThat(files.toList()).isEmpty();
        }
    }

    @Test
    @DisplayName("ハードリンク非対応の保存先では一時ファイルを残さない")
    void unsupportedHardLinksLeaveNoTemporaryFile() throws Exception {
        Path archive = tempDir.resolve("reports.zip");
        try (var fs = FileSystems.newFileSystem(archive, Map.of("create", "true", "enablePosixFileAttributes", "true"))) {
            Path directory = fs.getPath("/");
            R02FileStore store = new R02FileStore(directory, CLOCK, "rw-r-----");

            assertThatThrownBy(() -> store.write(LocalDate.of(2027, 3, 1), List.of(), () -> { }))
                .isInstanceOf(UnsupportedOperationException.class);
            try (var files = Files.list(directory)) {
                assertThat(files.toList()).isEmpty();
            }
        }
    }
}
