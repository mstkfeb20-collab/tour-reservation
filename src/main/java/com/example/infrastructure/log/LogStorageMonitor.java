package com.example.infrastructure.log;

import com.example.application.log.AppLogger;
import com.example.domain.log.LogLevel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.stream.Stream;
import org.springframework.scheduling.annotation.Scheduled;

/** Periodically warns when the combined local application and operation logs reach 80% of 10 GB. */
public final class LogStorageMonitor {

    static final long WARNING_BYTES = 8L * 1024 * 1024 * 1024;
    static final long MAXIMUM_BYTES = 10L * 1024 * 1024 * 1024;
    private static final ZoneId JST = ZoneId.of("Asia/Tokyo");

    private final Path directory;
    private final AppLogger log;
    private final Clock clock;
    private LocalDate lastWarningDate;

    public LogStorageMonitor(Path directory, AppLogger log, Clock clock) {
        this.directory = directory;
        this.log = log;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.logging.capacity-check-interval:PT5M}",
        initialDelayString = "${app.logging.capacity-check-interval:PT5M}")
    public synchronized void check() {
        long bytes;
        try {
            bytes = directoryBytes();
        } catch (IOException e) {
            log.log(LogLevel.WARN, "LOG_STORAGE_SCAN_FAILED", "-", "logging", "result=IO_FAILURE", null);
            return;
        }

        LocalDate today = LocalDate.now(clock.withZone(JST));
        if (bytes < WARNING_BYTES) {
            lastWarningDate = null;
        } else if (lastWarningDate == null || !lastWarningDate.equals(today)) {
            String result = "usedBytes=" + bytes + ",maximumBytes=" + MAXIMUM_BYTES;
            log.log(LogLevel.WARN, "LOG_STORAGE_80_PERCENT", "-", "logging", result, null);
            lastWarningDate = today;
        }
    }

    private long directoryBytes() throws IOException {
        if (!Files.isDirectory(directory)) {
            return 0;
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            return paths.filter(path -> Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                .mapToLong(path -> {
                    try {
                        return Files.size(path);
                    } catch (IOException e) {
                        throw new SizeReadFailure(e);
                    }
                })
                .reduce(0L, (total, size) -> total > Long.MAX_VALUE - size ? Long.MAX_VALUE : total + size);
        } catch (SizeReadFailure e) {
            throw e.ioException;
        }
    }

    private static final class SizeReadFailure extends RuntimeException {
        private final IOException ioException;

        SizeReadFailure(IOException cause) {
            super(cause);
            this.ioException = cause;
        }
    }
}
