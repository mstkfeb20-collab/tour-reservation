package com.example.infrastructure.banktransfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatterBuilder;
import java.util.Arrays;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22009")
@DisplayName("REQ-22009 IF-11ファイルとトレーラ")
class If11FileParserTest {

    private static final If11FixedWidthLayout DETAIL_LAYOUT = new If11FixedWidthLayout(
        StandardCharsets.US_ASCII, 200, new If11FixedWidthLayout.Field(0, 1), "2",
        new If11FixedWidthLayout.Field(7, 13),
        new DateTimeFormatterBuilder().appendValueReduced(java.time.temporal.ChronoField.YEAR, 2, 2, 2000)
            .appendPattern("MMdd").toFormatter(),
        null, new If11FixedWidthLayout.Field(19, 29), new If11FixedWidthLayout.Field(49, 97),
        new If11FixedWidthLayout.Field(1, 7), new If11FixedWidthLayout.Field(127, 128),
        Set.of(""), Set.of("1"));
    private final If11FileParser parser = new If11FileParser(
        If11FileParser.Layout.standard(StandardCharsets.US_ASCII, true),
        new If11FixedWidthParser(DETAIL_LAYOUT));

    @Test
    @Tag("S-26-009/D-15001/7")
    @DisplayName("標準固定長の明細と一致するトレーラから入金と取消を読む")
    void parsesStandardFileAndChecksTrailerTotals() {
        byte[] file = file(1250, 300, true, true);

        If11FileParser.ParsedFile parsed = parser.parse(file);

        assertThat(parsed.accountNumber()).isEqualTo("0000123");
        assertThat(parsed.details()).hasSize(2);
        assertThat(parsed.details().get(0).depositDate()).isEqualTo(LocalDate.of(2027, 1, 2));
        assertThat(parsed.details().get(0).amount()).isEqualTo(1250);
        assertThat(parsed.details().get(0).remitterName()).isEqualTo("DUMMY");
        assertThat(parsed.details().get(0).inquiryNo()).isEqualTo("000001");
        assertThat(parsed.details().get(0).accountNumber()).isEqualTo("0000123");
        assertThat(parsed.details().get(0).cancellationOrCorrection()).isFalse();
        assertThat(parsed.details().get(1).amount()).isEqualTo(300);
        assertThat(parsed.details().get(1).cancellationOrCorrection()).isTrue();
    }

    @Test
    @Tag("S-26-009/D-15001/7")
    @DisplayName("件数・金額の不一致、欠けたレコード、誤ったレコード順をファイル異常として拒否する")
    void rejectsInvalidFileTotalsAndStructure() {
        assertThatThrownBy(() -> parser.parse(file(1250, 300, false, true)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse(file(1250, 300, true, false)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse(Arrays.copyOf(file(1250, 300, true, true), 1007)))
            .isInstanceOf(IllegalArgumentException.class);
        byte[] wrongHeader = file(1250, 300, true, true);
        wrongHeader[0] = '2';
        assertThatThrownBy(() -> parser.parse(wrongHeader)).isInstanceOf(IllegalArgumentException.class);
        byte[] wrongTrailer = file(1250, 300, true, true);
        wrongTrailer[606] = '2';
        assertThatThrownBy(() -> parser.parse(wrongTrailer)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @Tag("S-26-009/D-15001/28")
    @DisplayName("複数組の口座と件数・金額をそれぞれ検証する")
    void parsesMultipleGroups() {
        byte[] first = file(1250, 300, true, true);
        byte[] second = file(500, 100, true, true);
        put(second, 60, "0000456");

        If11FileParser.ParsedFile parsed = parser.parse(combine(first, second));

        assertThat(parsed.accountNumber()).isEqualTo("0000123");
        assertThat(parsed.details()).extracting(If11FixedWidthParser.If11Detail::accountNumber)
            .containsExactly("0000123", "0000123", "0000456", "0000456");
        assertThat(parsed.details()).extracting(If11FixedWidthParser.If11Detail::amount)
            .containsExactly(1250L, 300L, 500L, 100L);
    }

    @Test
    @Tag("S-26-009/D-15001/28")
    @DisplayName("振込3件と取消1件をそれぞれのトレーラ合計で検証する")
    void checksSeparateRegularAndCancellationTotals() {
        byte[] base = file(1250, 300, true, true);
        byte[] expanded = new byte[base.length + 2 * 202];
        int trailerOffset = 3 * 202;
        System.arraycopy(base, 0, expanded, 0, trailerOffset);
        for (int i = 0; i < 2; i++) {
            System.arraycopy(base, 202, expanded, trailerOffset + i * 202, 202);
        }
        System.arraycopy(base, trailerOffset, expanded, trailerOffset + 2 * 202, base.length - trailerOffset);
        put(expanded, trailerOffset + 2 * 202 + 1, "000003");
        put(expanded, trailerOffset + 2 * 202 + 7, "000000003750");

        assertThat(parser.parse(expanded).details()).hasSize(4);
    }

    @Test
    @Tag("S-26-009/D-15001/29")
    @DisplayName("どの組でもトレーラが不一致ならファイル全体を拒否する")
    void rejectsAnyInvalidGroup() {
        byte[] valid = file(1250, 300, true, true);
        byte[] invalidCount = file(500, 100, false, true);
        byte[] invalidAmount = file(500, 100, true, false);

        assertThatThrownBy(() -> parser.parse(combine(invalidCount, valid)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse(combine(valid, invalidCount)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse(combine(valid, invalidAmount)))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @Tag("S-26-009/D-15001/28")
    @DisplayName("エンドレコードの後のデータや途中のエンドレコードを拒否する")
    void rejectsRecordsAfterEnd() {
        byte[] valid = file(1250, 300, true, true);
        byte[] afterEnd = Arrays.copyOf(valid, valid.length + 202);
        afterEnd[valid.length] = '\r';
        afterEnd[valid.length + 1] = '\n';
        System.arraycopy(record(), 0, afterEnd, valid.length + 2, 200);
        assertThatThrownBy(() -> parser.parse(afterEnd)).isInstanceOf(IllegalArgumentException.class);

        byte[] earlyEnd = combine(valid, valid);
        earlyEnd[4 * 202] = '9';
        assertThatThrownBy(() -> parser.parse(earlyEnd)).isInstanceOf(IllegalArgumentException.class);

        byte[] missingTrailer = file(1250, 300, true, true);
        missingTrailer[3 * 202] = '2';
        assertThatThrownBy(() -> parser.parse(missingTrailer)).isInstanceOf(IllegalArgumentException.class);
    }

    private static byte[] combine(byte[] first, byte[] second) {
        int firstWithoutEnd = first.length - 200;
        byte[] result = Arrays.copyOf(first, firstWithoutEnd + second.length);
        System.arraycopy(second, 0, result, firstWithoutEnd, second.length);
        return result;
    }

    private static byte[] file(
        long regularAmount, long cancellationAmount, boolean matchingCount, boolean matchingAmounts) {
        byte[] header = record();
        put(header, 0, "1");
        put(header, 1, "01");
        put(header, 60, "0000123");

        byte[] regular = detail("000001", regularAmount, "DUMMY", " ");
        byte[] cancellation = detail("000002", cancellationAmount, "FAKE", "1");

        byte[] trailer = record();
        put(trailer, 0, "8");
        put(trailer, 1, matchingCount ? "000001" : "000002");
        put(trailer, 7, String.format("%012d", regularAmount + (matchingAmounts ? 0 : 1)));
        put(trailer, 19, "000001");
        put(trailer, 25, String.format("%012d", cancellationAmount + (matchingAmounts ? 0 : 1)));
        byte[] end = record();
        put(end, 0, "9");

        byte[] bytes = new byte[5 * 202 - 2];
        int offset = 0;
        for (byte[] row : new byte[][] {header, regular, cancellation, trailer, end}) {
            System.arraycopy(row, 0, bytes, offset, row.length);
            offset += row.length;
            if (offset < bytes.length) {
                bytes[offset++] = '\r';
                bytes[offset++] = '\n';
            }
        }
        return bytes;
    }

    private static byte[] detail(String inquiry, long amount, String remitter, String cancellation) {
        byte[] row = record();
        put(row, 0, "2");
        put(row, 1, inquiry);
        put(row, 7, "270102");
        put(row, 19, String.format("%010d", amount));
        put(row, 49, remitter);
        put(row, 127, cancellation);
        return row;
    }

    private static byte[] record() {
        byte[] result = new byte[200];
        Arrays.fill(result, (byte) ' ');
        return result;
    }

    private static void put(byte[] record, int start, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(bytes, 0, record, start, bytes.length);
    }
}
