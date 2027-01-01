package com.example.infrastructure.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-25001")
@DisplayName("REQ-25001 R-02のCSV")
class R02CsvWriterTest {

    private final R02CsvWriter writer = new R02CsvWriter();

    @Test
    @Tag("S-26-009/D-15001/9")
    @DisplayName("UTF-8 BOM付き、CRLF、ヘッダーのCSVを業務日付と作成日時のファイル名で作る")
    void writesUtf8BomCrLfAndFileName() {
        byte[] bytes = writer.write(List.of());
        String csv = new String(bytes, StandardCharsets.UTF_8);

        assertThat(bytes).startsWith((byte) 0xef, (byte) 0xbb, (byte) 0xbf);
        assertThat(csv).isEqualTo("\ufeff入金日,照会番号,入金先口座番号,振込依頼人名,入金額,予約番号,旅行代金,"
            + "入金累計,不足額,不一致理由\r\n");
        assertThat(writer.fileName(LocalDate.of(2027, 1, 2), LocalDateTime.of(2027, 1, 2, 3, 4, 5)))
            .isEqualTo("R-02_入金不一致リスト_20270102_20270102030405.csv");
    }

    @Test
    @Tag("S-26-009/D-15001/10")
    @DisplayName("取消訂正明細を含む明細の後に理由別合計行を出す")
    void appendsReasonTotalsAfterDetailRows() {
        byte[] bytes = writer.write(List.of(row("依頼人", "金額不足", 300),
            row("取消対象", "取消・訂正の明細", 500)));
        String csv = new String(bytes, StandardCharsets.UTF_8);
        String[] lines = csv.substring(1).split("\r\n");

        assertThat(lines).hasSize(5);
        assertThat(lines[1]).contains("依頼人,300").endsWith("金額不足");
        assertThat(lines[2]).contains("取消対象,500").endsWith("取消・訂正の明細");
        assertThat(lines[3]).isEqualTo("合計,金額不足,1,300,,,,,,");
        assertThat(lines[4]).isEqualTo("合計,取消・訂正の明細,1,500,,,,,,");
    }

    @Test
    @Tag("S-26-009/D-15001/11")
    @DisplayName("CSV特殊文字をRFC 4180で囲み、数式として評価される値を無害化する")
    void escapesCsvAndFormulaValues() {
        String csv = new String(writer.write(List.of(new R02CsvWriter.Row(LocalDate.of(2027, 1, 2), "INQ",
            "0000000000", "=1+1,\"test\"\r\nnext", 300, null, null, null, null, "割り当てのない口座"))),
            StandardCharsets.UTF_8);

        assertThat(csv).contains("\"'=1+1,\"\"test\"\"\r\nnext\"");
        assertThat(csv).contains("合計,割り当てのない口座,1,300");
    }

    private static R02CsvWriter.Row row(String remitter, String reason, long amount) {
        return new R02CsvWriter.Row(LocalDate.of(2027, 1, 2), "INQ", "0000000000", remitter, amount,
            null, null, null, null, reason);
    }
}
