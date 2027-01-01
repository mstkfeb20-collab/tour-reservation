package com.example.infrastructure.banktransfer;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Validates the complete fixed-width file and its trailer before exposing any detail records. */
public final class If11FileParser {

    private final Layout layout;
    private final If11FixedWidthParser detailParser;

    public If11FileParser(Layout layout, If11FixedWidthParser detailParser) {
        this.layout = Objects.requireNonNull(layout);
        this.detailParser = Objects.requireNonNull(detailParser);
    }

    public ParsedFile parse(byte[] bytes) {
        Objects.requireNonNull(bytes);
        List<byte[]> records = records(bytes);
        if (records.size() < 3) {
            throw invalidFile();
        }

        byte[] end = records.getLast();
        if (!field(end, layout.recordType()).equals(layout.endRecordType())) {
            throw invalidFile();
        }

        List<If11FixedWidthParser.If11Detail> details = new ArrayList<>();
        String firstAccountNumber = null;
        int index = 0;
        while (index < records.size() - 1) {
            byte[] header = records.get(index++);
            if (!field(header, layout.recordType()).equals(layout.headerRecordType())
                || !field(header, layout.headerFormatCode()).equals(layout.headerFormatCodeValue())) {
                throw invalidFile();
            }
            String accountNumber = field(header, layout.headerAccountNumber());
            if (!accountNumber.matches("[0-9]+")) {
                throw invalidFile();
            }
            if (firstAccountNumber == null) {
                firstAccountNumber = accountNumber;
            }
            long regularAmount = 0;
            long cancellationAmount = 0;
            int regularCount = 0;
            int cancellationCount = 0;
            while (index < records.size() - 1
                && !field(records.get(index), layout.recordType()).equals(layout.trailerRecordType())) {
                If11FixedWidthParser.If11Detail detail = detailParser.parse(records.get(index++), accountNumber);
                details.add(detail);
                if (detail.cancellationOrCorrection()) {
                    cancellationCount = Math.addExact(cancellationCount, 1);
                    cancellationAmount = Math.addExact(cancellationAmount, detail.amount());
                } else {
                    regularCount = Math.addExact(regularCount, 1);
                    regularAmount = Math.addExact(regularAmount, detail.amount());
                }
            }
            if (index >= records.size() - 1) {
                throw invalidFile();
            }
            byte[] trailer = records.get(index++);
            if (regularCount != number(trailer, layout.regularCount())
                || regularAmount != number(trailer, layout.regularAmount())
                || cancellationCount != number(trailer, layout.cancellationCount())
                || cancellationAmount != number(trailer, layout.cancellationAmount())) {
                throw invalidFile();
            }
        }
        if (firstAccountNumber == null) {
            throw invalidFile();
        }
        return new ParsedFile(firstAccountNumber, details);
    }

    private List<byte[]> records(byte[] bytes) {
        List<byte[]> result = new ArrayList<>();
        int offset = 0;
        while (offset < bytes.length) {
            if (bytes.length - offset < layout.recordLength()) {
                throw invalidFile();
            }
            byte[] record = new byte[layout.recordLength()];
            System.arraycopy(bytes, offset, record, 0, record.length);
            result.add(record);
            offset += record.length;
            if (offset < bytes.length && layout.allowCrLf()) {
                if (bytes[offset] != '\r' || offset + 1 >= bytes.length || bytes[offset + 1] != '\n') {
                    throw invalidFile();
                }
                offset += 2;
            }
        }
        return result;
    }

    private String field(byte[] record, If11FixedWidthLayout.Field field) {
        try {
            return layout.charset().newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(record, field.start(), field.end() - field.start())).toString().strip();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("IF-11の文字コードが不正です", e);
        }
    }

    private long number(byte[] record, If11FixedWidthLayout.Field field) {
        String value = field(record, field);
        if (!value.matches("[0-9]+")) {
            throw invalidFile();
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw invalidFile();
        }
    }

    private static IllegalArgumentException invalidFile() {
        return new IllegalArgumentException("IF-11ファイルの構造またはトレーラ合計が不正です");
    }

    public record Layout(
        Charset charset,
        int recordLength,
        boolean allowCrLf,
        If11FixedWidthLayout.Field recordType,
        String headerRecordType,
        If11FixedWidthLayout.Field headerFormatCode,
        String headerFormatCodeValue,
        If11FixedWidthLayout.Field headerAccountNumber,
        String trailerRecordType,
        String endRecordType,
        If11FixedWidthLayout.Field regularCount,
        If11FixedWidthLayout.Field regularAmount,
        If11FixedWidthLayout.Field cancellationCount,
        If11FixedWidthLayout.Field cancellationAmount) {

        public Layout {
            Objects.requireNonNull(charset);
            Objects.requireNonNull(recordType);
            Objects.requireNonNull(headerRecordType);
            Objects.requireNonNull(headerFormatCode);
            Objects.requireNonNull(headerFormatCodeValue);
            Objects.requireNonNull(headerAccountNumber);
            Objects.requireNonNull(trailerRecordType);
            Objects.requireNonNull(endRecordType);
            Objects.requireNonNull(regularCount);
            Objects.requireNonNull(regularAmount);
            Objects.requireNonNull(cancellationCount);
            Objects.requireNonNull(cancellationAmount);
            List.of(recordType, headerFormatCode, headerAccountNumber, regularCount, regularAmount,
                cancellationCount, cancellationAmount).forEach(field -> {
                    if (field.end() > recordLength) {
                        throw new IllegalArgumentException("IF-11のファイル項目がレコード幅を超えています");
                    }
                });
            if (recordLength <= 0 || headerRecordType.isBlank() || headerFormatCodeValue.isBlank()
                || trailerRecordType.isBlank() || endRecordType.isBlank()) {
                throw new IllegalArgumentException("IF-11のファイルレイアウト設定が不正です");
            }
        }

        public static Layout standard(Charset charset, boolean allowCrLf) {
            return new Layout(charset, 200, allowCrLf, new If11FixedWidthLayout.Field(0, 1),
                "1", new If11FixedWidthLayout.Field(1, 3), "01",
                new If11FixedWidthLayout.Field(60, 67), "8", "9",
                new If11FixedWidthLayout.Field(1, 7), new If11FixedWidthLayout.Field(7, 19),
                new If11FixedWidthLayout.Field(19, 25), new If11FixedWidthLayout.Field(25, 37));
        }
    }

    /** accountNumber は先頭の組の口座。各明細の口座は details の accountNumber を使う。 */
    public record ParsedFile(String accountNumber, List<If11FixedWidthParser.If11Detail> details) {
        public ParsedFile {
            Objects.requireNonNull(accountNumber);
            details = List.copyOf(details);
        }
    }
}
