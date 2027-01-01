package com.example.infrastructure.banktransfer;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.Set;

public final class If11FixedWidthParser {

    private final If11FixedWidthLayout layout;

    public If11FixedWidthParser(If11FixedWidthLayout layout) {
        this.layout = Objects.requireNonNull(layout);
    }

    public If11Detail parse(byte[] record) {
        return parse(record, null);
    }

    public If11Detail parse(byte[] record, String accountNumberOverride) {
        Objects.requireNonNull(record);
        if (record.length != layout.recordLength()) {
            throw new IllegalArgumentException("IF-11明細のレコード長が不正です");
        }
        if (!field(record, layout.recordType()).equals(layout.detailRecordType())) {
            throw new IllegalArgumentException("IF-11レコード種別が明細ではありません");
        }
        LocalDate depositDate;
        try {
            depositDate = LocalDate.parse(field(record, layout.depositDate()), layout.depositDateFormat());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("IF-11の勘定日が不正です", e);
        }
        String accountNumber = accountNumberOverride == null
            ? layout.accountNumber() == null ? "" : field(record, layout.accountNumber())
            : accountNumberOverride;
        String amountText = field(record, layout.amount());
        String remitterName = field(record, layout.remitterName());
        String inquiryNo = field(record, layout.inquiryNo());
        String entryType = field(record, layout.entryType());
        boolean cancellation = contains(layout.cancellationEntryTypes(), entryType);
        if (!cancellation && !contains(layout.normalEntryTypes(), entryType)) {
            throw new IllegalArgumentException("IF-11の明細区分が不正です");
        }
        long amount;
        try {
            amount = Long.parseLong(amountText);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("IF-11の入金額が不正です", e);
        }
        if (!accountNumber.matches("[0-9]+") || inquiryNo.isEmpty() || !amountText.matches("[0-9]+") || amount <= 0) {
            throw new IllegalArgumentException("IF-11の必須項目が不正です");
        }
        return new If11Detail(depositDate, accountNumber, amount, remitterName, inquiryNo, cancellation);
    }

    private String field(byte[] record, If11FixedWidthLayout.Field field) {
        try {
            return layout.charset().newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(record, field.start(), field.end() - field.start()))
                .toString().strip();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("IF-11の文字コードが不正です", e);
        }
    }

    private static boolean contains(Set<String> values, String value) {
        return values.contains(value);
    }

    public record If11Detail(
        LocalDate depositDate,
        String accountNumber,
        long amount,
        String remitterName,
        String inquiryNo,
        boolean cancellationOrCorrection) {
    }
}
