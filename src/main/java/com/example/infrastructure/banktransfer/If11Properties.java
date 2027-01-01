package com.example.infrastructure.banktransfer;

import java.nio.charset.Charset;
import java.nio.file.Path;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.bank-transfer.if11")
public record If11Properties(
    String charset,
    int recordLength,
    boolean allowCrLf,
    String inputDirectory,
    String inputFileNamePattern,
    String reportDirectory,
    String reportPermissions,
    String headerRecordType,
    String headerFormatCodeValue,
    String detailRecordType,
    String trailerRecordType,
    String endRecordType,
    int twoDigitYearBase,
    Set<String> normalEntryTypes,
    Set<String> cancellationEntryTypes,
    Range recordType,
    Range headerFormatCode,
    Range headerAccountNumber,
    Range detailDepositDate,
    Range detailAmount,
    Range detailRemitterName,
    Range detailInquiryNo,
    Range detailEntryType,
    Range trailerRegularCount,
    Range trailerRegularAmount,
    Range trailerCancellationCount,
    Range trailerCancellationAmount) {

    public If11FixedWidthParser detailParser() {
        Charset encoding = Charset.forName(charset);
        If11FixedWidthLayout detailLayout = new If11FixedWidthLayout(encoding, recordLength,
            recordType.field(), detailRecordType, detailDepositDate.field(),
            new DateTimeFormatterBuilder().appendValueReduced(ChronoField.YEAR, 2, 2, twoDigitYearBase)
                .appendPattern("MMdd").toFormatter().withResolverStyle(ResolverStyle.STRICT),
            null, detailAmount.field(), detailRemitterName.field(), detailInquiryNo.field(),
            detailEntryType.field(), normalEntryTypes, cancellationEntryTypes);
        return new If11FixedWidthParser(detailLayout);
    }

    public If11FileParser fileParser() {
        Charset encoding = Charset.forName(charset);
        If11FileParser.Layout fileLayout = new If11FileParser.Layout(encoding, recordLength, allowCrLf,
            recordType.field(), headerRecordType, headerFormatCode.field(), headerFormatCodeValue,
            headerAccountNumber.field(), trailerRecordType, endRecordType,
            trailerRegularCount.field(), trailerRegularAmount.field(), trailerCancellationCount.field(),
            trailerCancellationAmount.field());
        return new If11FileParser(fileLayout, detailParser());
    }

    public Path inputFile(java.time.LocalDate businessDate) {
        return Path.of(inputDirectory).resolve(inputFileNamePattern.formatted(
            java.time.format.DateTimeFormatter.BASIC_ISO_DATE.format(businessDate))).normalize();
    }

    public Path reportDirectoryPath() {
        return Path.of(reportDirectory).normalize();
    }

    public record Range(int start, int end) {
        If11FixedWidthLayout.Field field() {
            return new If11FixedWidthLayout.Field(start, end);
        }
    }
}
