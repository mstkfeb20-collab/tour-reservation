package com.example.infrastructure.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("REQ-22009")
@DisplayName("REQ-22009 R-02の保存")
class R02FileStoreTest {

    @TempDir Path tempDir;

    @Test
    @DisplayName("ハードリンク非対応の保存先では一時ファイルを残さない")
    void unsupportedHardLinksLeaveNoTemporaryFile() throws Exception {
        Path archive = tempDir.resolve("reports.zip");
        try (var fs = FileSystems.newFileSystem(archive, Map.of("create", "true"))) {
            Path directory = fs.getPath("/");
            R02FileStore store = new R02FileStore(directory);

            assertThatThrownBy(() -> store.write(LocalDate.of(2027, 3, 1), List.of(), () -> { }))
                .isInstanceOf(UnsupportedOperationException.class);
            try (var files = Files.list(directory)) {
                assertThat(files.toList()).isEmpty();
            }
        }
    }
}
