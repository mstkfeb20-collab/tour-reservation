package com.example.infrastructure.log;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.application.log.AppLogger;
import com.example.domain.log.LogLevel;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogStorageMonitorTest {

    @TempDir
    Path directory;

    @Test
    @DisplayName("合計8GB到達時に警告し、超過中は日ごとにだけ繰り返す")
    void warnsAtThresholdAndOncePerDayWhileExceeded() throws IOException {
        Path log = directory.resolve("application.log");
        try (FileChannel channel = FileChannel.open(log, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            channel.position(LogStorageMonitor.WARNING_BYTES - 1);
            channel.write(ByteBuffer.wrap(new byte[] {0}));
        }
        MutableClock clock = new MutableClock(Instant.parse("2025-01-01T00:00:00Z"));
        List<String> lines = new ArrayList<>();
        AppLogger appLogger = new AppLogger((level, line) -> lines.add(level + "|" + line), clock);
        LogStorageMonitor monitor = new LogStorageMonitor(directory, appLogger, clock);

        monitor.check();
        monitor.check();
        assertThat(lines).hasSize(1).allSatisfy(line -> assertThat(line)
            .contains("WARN", "LOG_STORAGE_80_PERCENT", "usedBytes=8000000000"));

        clock.advance(Duration.ofDays(1));
        monitor.check();
        assertThat(lines).hasSize(2);

        Files.delete(log);
        monitor.check();
        assertThat(lines).hasSize(2);
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("Asia/Tokyo");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
