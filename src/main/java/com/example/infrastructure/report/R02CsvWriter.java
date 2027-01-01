package com.example.infrastructure.report;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class R02CsvWriter {

    private static final String[] HEADER = {
        "入金日", "照会番号", "入金先口座番号", "振込依頼人名", "入金額", "予約番号", "旅行代金",
        "入金累計", "不足額", "不一致理由"
    };
    private static final String CRLF = "\r\n";
    private static final DateTimeFormatter BUSINESS_DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final DateTimeFormatter CREATED_AT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    public byte[] write(List<Row> rows) {
        StringBuilder csv = new StringBuilder();
        append(csv, List.of(HEADER));
        Map<String, Summary> summaries = new LinkedHashMap<>();
        for (Row row : rows) {
            append(csv, row.columns());
            Summary current = summaries.getOrDefault(row.reason(), new Summary(0, 0));
            summaries.put(row.reason(), new Summary(current.count() + 1,
                Math.addExact(current.amount(), row.amount())));
        }
        summaries.forEach((reason, summary) -> append(csv,
            List.of("合計", reason, Long.toString(summary.count()), Long.toString(summary.amount()),
                "", "", "", "", "", "")));
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        result.writeBytes(new byte[] {(byte) 0xef, (byte) 0xbb, (byte) 0xbf});
        result.writeBytes(csv.toString().getBytes(StandardCharsets.UTF_8));
        return result.toByteArray();
    }

    public String fileName(LocalDate businessDate, LocalDateTime createdAt) {
        return "R-02_入金不一致リスト_" + BUSINESS_DATE.format(businessDate) + "_"
            + CREATED_AT.format(createdAt) + ".csv";
    }

    private static void append(StringBuilder csv, List<String> columns) {
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                csv.append(',');
            }
            csv.append(escape(columns.get(i)));
        }
        csv.append(CRLF);
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        if (value.isEmpty()) {
            return value;
        }
        char first = value.charAt(0);
        String safe = first == '=' || first == '+' || first == '-' || first == '@' || first == '\t'
            || first == '\r' || first == '\n' ? "'" + value : value;
        if (safe.indexOf(',') >= 0 || safe.indexOf('"') >= 0 || safe.indexOf('\r') >= 0 || safe.indexOf('\n') >= 0) {
            return '"' + safe.replace("\"", "\"\"") + '"';
        }
        return safe;
    }

    public record Row(
        LocalDate depositDate,
        String inquiryNo,
        String accountNumber,
        String remitterName,
        long amount,
        String reservationNo,
        Long savedTotalPrice,
        Long paidAmount,
        Long shortage,
        String reason) {

        public Row {
            if (depositDate == null || inquiryNo == null || accountNumber == null || remitterName == null
                || amount <= 0 || reason == null || reason.isBlank() || (shortage != null && shortage < 0)) {
                throw new IllegalArgumentException("R-02の明細が不正です");
            }
        }

        private List<String> columns() {
            return List.of(depositDate.toString(), inquiryNo, accountNumber, remitterName, Long.toString(amount),
                nullable(reservationNo),                 nullable(savedTotalPrice), nullable(paidAmount), nullable(shortage), reason);
        }

        private static String nullable(Object value) {
            return value == null ? "" : value.toString();
        }
    }

    private record Summary(long count, long amount) {
    }
}
