package com.example.infrastructure.report;

import com.example.domain.job.FilePurgeTarget;
import com.example.domain.time.BusinessTime;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class R02FilePurgeTarget implements FilePurgeTarget {

    private static final String PREFIX = "R-02_入金不一致リスト_";
    private static final String SUFFIX = ".csv";
    private static final Pattern ID = Pattern.compile("[0-9]{8}_[0-9]{14}");
    private static final DateTimeFormatter TIMESTAMP =
        DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withResolverStyle(ResolverStyle.STRICT);
    private final Path directory;
    private final int retentionDays;

    public R02FilePurgeTarget(Path directory, int retentionDays) {
        if (retentionDays < 1) {
            throw new IllegalArgumentException("R-02 retention must be positive");
        }
        this.directory = directory;
        this.retentionDays = retentionDays;
    }

    @Override
    public String name() {
        return "r02_files";
    }

    @Override
    public List<String> expired(Instant asOf, int limit) {
        LocalDate threshold = asOf.atZone(BusinessTime.JST).toLocalDate().minusDays(retentionDays);
        List<String> result = new ArrayList<>();
        try (var files = Files.newDirectoryStream(directory, PREFIX + "*" + SUFFIX)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                String id = name.substring(PREFIX.length(), name.length() - SUFFIX.length());
                if (valid(id) && LocalDate.parse(id.substring(0, 8), DateTimeFormatter.BASIC_ISO_DATE)
                    .isBefore(threshold) && Files.readAttributes(file, BasicFileAttributes.class,
                        LinkOption.NOFOLLOW_LINKS).isRegularFile()) {
                    result.add(id);
                    if (result.size() == limit) {
                        break;
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return result;
    }

    @Override
    public boolean delete(String id, Instant asOf) {
        if (!valid(id)) {
            throw new IllegalArgumentException("R-02 file name is invalid");
        }
        Path file = directory.resolve(PREFIX + id + SUFFIX);
        try {
            if (!Files.readAttributes(directory, BasicFileAttributes.class).isDirectory()) {
                throw new IllegalStateException("R-02 directory is not a directory");
            }
            BasicFileAttributes attributes;
            try {
                attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (NoSuchFileException e) {
                return true;
            }
            if (!attributes.isRegularFile()) {
                throw new IllegalStateException("R-02 is not a regular file");
            }
            LocalDate threshold = asOf.atZone(BusinessTime.JST).toLocalDate().minusDays(retentionDays);
            if (!LocalDate.parse(id.substring(0, 8), DateTimeFormatter.BASIC_ISO_DATE).isBefore(threshold)) {
                return false;
            }
            Files.delete(file);
            return true;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static boolean valid(String id) {
        if (!ID.matcher(id).matches()) {
            return false;
        }
        try {
            LocalDate.parse(id.substring(0, 8), DateTimeFormatter.BASIC_ISO_DATE);
            LocalDateTime.parse(id.substring(9), TIMESTAMP);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }
}
