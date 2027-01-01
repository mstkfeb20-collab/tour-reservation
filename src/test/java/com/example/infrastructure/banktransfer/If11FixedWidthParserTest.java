package com.example.infrastructure.banktransfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-24002")
@DisplayName("REQ-24002 IF-11固定長明細")
class If11FixedWidthParserTest {

    private static final If11FixedWidthLayout LAYOUT = new If11FixedWidthLayout(StandardCharsets.US_ASCII, 39,
        new If11FixedWidthLayout.Field(0, 1), "D",
        new If11FixedWidthLayout.Field(1, 9),
        DateTimeFormatter.ofPattern("uuuuMMdd").withResolverStyle(ResolverStyle.STRICT),
        new If11FixedWidthLayout.Field(9, 19), new If11FixedWidthLayout.Field(19, 25),
        new If11FixedWidthLayout.Field(25, 32), new If11FixedWidthLayout.Field(32, 38),
        new If11FixedWidthLayout.Field(38, 39), Set.of("0"), Set.of("1", "2"));
    private final If11FixedWidthParser parser = new If11FixedWidthParser(LAYOUT);

    @Test
    @Tag("S-24-002/D-07002/1")
    @Tag("S-24-002/D-07002/2")
    @DisplayName("設定された固定長項目から勘定日・口座・金額・依頼人・照会番号・取消区分を読む")
    void parsesDetailUsingBankAgreedLayout() {
        If11FixedWidthParser.If11Detail detail = parser.parse(
            "D202701020000000000001250DUMMY  TEST011".getBytes(StandardCharsets.US_ASCII));

        assertThat(detail.depositDate()).isEqualTo(LocalDate.of(2027, 1, 2));
        assertThat(detail.accountNumber()).isEqualTo("0000000000");
        assertThat(detail.amount()).isEqualTo(1250);
        assertThat(detail.remitterName()).isEqualTo("DUMMY");
        assertThat(detail.inquiryNo()).isEqualTo("TEST01");
        assertThat(detail.cancellationOrCorrection()).isTrue();
    }

    @Test
    @Tag("S-24-002/D-07002/2")
    @DisplayName("不正なレコード長・日付・金額・区分を拒否する")
    void rejectsMalformedDetails() {
        assertThatThrownBy(() -> parser.parse("short".getBytes(StandardCharsets.US_ASCII)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse("X202701020000000000001250DUMMY  TEST011"
            .getBytes(StandardCharsets.US_ASCII))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse("D202702300000000000001250DUMMY  TEST010"
            .getBytes(StandardCharsets.US_ASCII))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse("D20270102000000000000ABCDDUMMY  TEST010"
            .getBytes(StandardCharsets.US_ASCII))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse("D202701020000000000001250DUMMY  TEST019"
            .getBytes(StandardCharsets.US_ASCII))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse("D20270102A00000000001250DUMMY  TEST010"
            .getBytes(StandardCharsets.US_ASCII))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse("D202701020000000000000000DUMMY  TEST010"
            .getBytes(StandardCharsets.US_ASCII))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse("D202701020000000000001250DUMMY      0"
            .getBytes(StandardCharsets.US_ASCII))).isInstanceOf(IllegalArgumentException.class);
        byte[] malformedCharset = "D202701020000000000001250DUMMY  TEST010"
            .getBytes(StandardCharsets.US_ASCII);
        malformedCharset[25] = (byte) 0xff;
        assertThatThrownBy(() -> parser.parse(malformedCharset)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @Tag("S-24-002/D-07002/1")
    @DisplayName("レイアウトの不正な範囲・区分値を拒否する")
    void rejectsInvalidLayout() {
        assertThatThrownBy(() -> new If11FixedWidthLayout(StandardCharsets.US_ASCII, 0,
            LAYOUT.recordType(), "D", LAYOUT.depositDate(), LAYOUT.depositDateFormat(), LAYOUT.accountNumber(),
            LAYOUT.amount(), LAYOUT.remitterName(), LAYOUT.inquiryNo(), LAYOUT.entryType(),
            LAYOUT.normalEntryTypes(), LAYOUT.cancellationEntryTypes()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new If11FixedWidthLayout(StandardCharsets.US_ASCII, 39,
            new If11FixedWidthLayout.Field(0, 2), "DD", LAYOUT.depositDate(), LAYOUT.depositDateFormat(),
            LAYOUT.accountNumber(), LAYOUT.amount(), LAYOUT.remitterName(), LAYOUT.inquiryNo(),
            LAYOUT.entryType(), LAYOUT.normalEntryTypes(), LAYOUT.cancellationEntryTypes()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new If11FixedWidthLayout(StandardCharsets.US_ASCII, 18,
            LAYOUT.recordType(), "D", LAYOUT.depositDate(), LAYOUT.depositDateFormat(), LAYOUT.accountNumber(),
            LAYOUT.amount(), LAYOUT.remitterName(), LAYOUT.inquiryNo(), LAYOUT.entryType(),
            LAYOUT.normalEntryTypes(), LAYOUT.cancellationEntryTypes()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new If11FixedWidthLayout(StandardCharsets.US_ASCII, 39,
            LAYOUT.recordType(), " ", LAYOUT.depositDate(), LAYOUT.depositDateFormat(), LAYOUT.accountNumber(),
            LAYOUT.amount(), LAYOUT.remitterName(), LAYOUT.inquiryNo(), LAYOUT.entryType(),
            LAYOUT.normalEntryTypes(), LAYOUT.cancellationEntryTypes()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new If11FixedWidthLayout(StandardCharsets.US_ASCII, 39,
            LAYOUT.recordType(), "D", LAYOUT.depositDate(), LAYOUT.depositDateFormat(), LAYOUT.accountNumber(),
            LAYOUT.amount(), LAYOUT.remitterName(), LAYOUT.inquiryNo(), LAYOUT.entryType(),
            Set.of(), LAYOUT.cancellationEntryTypes()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new If11FixedWidthLayout(StandardCharsets.US_ASCII, 39,
            LAYOUT.recordType(), "D", LAYOUT.depositDate(), LAYOUT.depositDateFormat(), LAYOUT.accountNumber(),
            LAYOUT.amount(), LAYOUT.remitterName(), LAYOUT.inquiryNo(), LAYOUT.entryType(),
            Set.of("0"), Set.of("0")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new If11FixedWidthLayout(StandardCharsets.US_ASCII, 39,
            LAYOUT.recordType(), "D", LAYOUT.depositDate(), LAYOUT.depositDateFormat(), LAYOUT.accountNumber(),
            LAYOUT.amount(), LAYOUT.remitterName(), LAYOUT.inquiryNo(), LAYOUT.entryType(),
            Set.of("00"), LAYOUT.cancellationEntryTypes()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new If11FixedWidthLayout.Field(0, 0))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
