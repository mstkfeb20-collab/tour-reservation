package com.example.domain.input;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;

/** 表示言語は日本語、日付は日本時間で西暦年月日（S-12-001/D-02016/1）。 */
public final class JapaneseFormat {

    public static final Locale LOCALE = Locale.JAPAN;
    public static final ZoneId ZONE = ZoneId.of("Asia/Tokyo");

    private JapaneseFormat() {
    }

    public static String date(LocalDate date) {
        return date.getYear() + "年" + date.getMonthValue() + "月" + date.getDayOfMonth() + "日";
    }

    public static String date(Instant instant) {
        return date(instant.atZone(ZONE).toLocalDate());
    }
}
