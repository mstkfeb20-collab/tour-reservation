package com.example.infrastructure.report;

import com.example.domain.time.BusinessTime;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

public final class R02FileStore {

    private static final long FILE_NAME_RESOLUTION_MILLIS = 1000;
    private final Path directory;
    private final Clock clock;
    private final Set<PosixFilePermission> permissions;
    private final R02CsvWriter writer = new R02CsvWriter();

    public R02FileStore(Path directory, Clock clock, String permissions) {
        this.directory = directory;
        this.clock = clock;
        this.permissions = PosixFilePermissions.fromString(permissions);
        if (!this.permissions.contains(PosixFilePermission.OWNER_READ)
            || !this.permissions.contains(PosixFilePermission.GROUP_READ)
            || this.permissions.contains(PosixFilePermission.OTHERS_READ)
            || this.permissions.contains(PosixFilePermission.OTHERS_WRITE)
            || this.permissions.contains(PosixFilePermission.OTHERS_EXECUTE)) {
            throw new IllegalArgumentException("R-02の権限には所有者とグループの読取権限が必要です");
        }
    }

    public void write(LocalDate businessDate, List<R02CsvWriter.Row> rows, Runnable ensureActive) {
        Path temporary = null;
        try {
            temporary = Files.createTempFile(directory, ".r02-", ".tmp");
            Files.write(temporary, writer.write(rows));
            Files.setPosixFilePermissions(temporary, permissions);
            ensureActive.run();
            try {
                publish(businessDate, temporary, ensureActive);
            } catch (FileAlreadyExistsException e) {
                try {
                    Thread.sleep(FILE_NAME_RESOLUTION_MILLIS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("R-02の出力待ちが中断されました", interrupted);
                }
                ensureActive.run();
                publish(businessDate, temporary, ensureActive);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        }
    }

    private void publish(LocalDate businessDate, Path temporary, Runnable ensureActive) throws IOException {
        Path destination = directory.resolve(writer.fileName(businessDate,
            LocalDateTime.ofInstant(clock.instant(), BusinessTime.JST)));
        String name = destination.getFileName().toString();
        String prefix = name.substring(0, name.length() - 18);
        try (var files = Files.newDirectoryStream(directory, prefix + "*.csv")) {
            for (Path file : files) {
                String existing = file.getFileName().toString();
                if (existing.matches(java.util.regex.Pattern.quote(prefix) + "[0-9]{14}\\.csv")
                    && existing.compareTo(name) > 0) {
                    throw new IllegalStateException("R-02の作成日時が前の版より前です");
                }
            }
        }
        ensureActive.run();
        Files.createLink(destination, temporary);
    }
}
