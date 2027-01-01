package com.example.infrastructure.report;

import com.example.domain.time.BusinessTime;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class R02FileStore {

    private final Path directory;
    private final R02CsvWriter writer = new R02CsvWriter();

    public R02FileStore(Path directory) {
        this.directory = directory;
    }

    public void write(LocalDate businessDate, List<R02CsvWriter.Row> rows) {
        Path temporary = null;
        try {
            Files.createDirectories(directory);
            temporary = Files.createTempFile(directory, ".r02-", ".tmp");
            Files.write(temporary, writer.write(rows));
            Path destination = directory.resolve(writer.fileName(businessDate, LocalDateTime.now(BusinessTime.JST)));
            Files.createLink(destination, temporary);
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
}
