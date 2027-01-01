package com.example.infrastructure.banktransfer;

import java.nio.charset.Charset;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Field ranges are byte offsets in the charset agreed with the bank. */
public record If11FixedWidthLayout(
    Charset charset,
    int recordLength,
    Field recordType,
    String detailRecordType,
    Field depositDate,
    DateTimeFormatter depositDateFormat,
    Field accountNumber,
    Field amount,
    Field remitterName,
    Field inquiryNo,
    Field entryType,
    Set<String> normalEntryTypes,
    Set<String> cancellationEntryTypes) {

    public If11FixedWidthLayout {
        Objects.requireNonNull(charset);
        Objects.requireNonNull(recordType);
        Objects.requireNonNull(detailRecordType);
        Objects.requireNonNull(depositDate);
        Objects.requireNonNull(depositDateFormat);
        depositDateFormat = depositDateFormat.withResolverStyle(ResolverStyle.STRICT);
        Objects.requireNonNull(amount);
        Objects.requireNonNull(remitterName);
        Objects.requireNonNull(inquiryNo);
        Objects.requireNonNull(entryType);
        normalEntryTypes = normalEntryTypes.stream().map(String::strip)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
        cancellationEntryTypes = cancellationEntryTypes.stream().map(String::strip)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (recordLength <= 0 || detailRecordType.isBlank() || normalEntryTypes.isEmpty()
            || cancellationEntryTypes.isEmpty() || !java.util.Collections.disjoint(normalEntryTypes,
                cancellationEntryTypes)) {
            throw new IllegalArgumentException("IF-11固定長レイアウトの設定が不正です");
        }
        List<Field> fields = new java.util.ArrayList<>(
            List.of(recordType, depositDate, amount, remitterName, inquiryNo, entryType));
        if (accountNumber != null) {
            fields.add(accountNumber);
        }
        fields.forEach(field -> {
            if (field.end() > recordLength) {
                throw new IllegalArgumentException("IF-11固定長レイアウトの項目がレコード幅を超えています");
            }
        });
        for (int i = 0; i < fields.size(); i++) {
            for (int j = i + 1; j < fields.size(); j++) {
                Field left = fields.get(i);
                Field right = fields.get(j);
                if (left.start() < right.end() && right.start() < left.end()) {
                    throw new IllegalArgumentException("IF-11固定長レイアウトの項目範囲が重複しています");
                }
            }
        }
        if (detailRecordType.getBytes(charset).length != recordType.end() - recordType.start()
            || java.util.stream.Stream.concat(normalEntryTypes.stream(), cancellationEntryTypes.stream())
                .anyMatch(type -> (type.isBlank() ? 1 : type.getBytes(charset).length)
                    != entryType.end() - entryType.start())) {
            throw new IllegalArgumentException("IF-11の区分値と項目幅が一致しません");
        }
    }

    public record Field(int start, int end) {
        public Field {
            if (start < 0 || end <= start) {
                throw new IllegalArgumentException("IF-11の項目範囲が不正です");
            }
        }
    }
}
