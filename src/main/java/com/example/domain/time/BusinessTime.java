package com.example.domain.time;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/** 業務の日時（S-11-001/D-14011）。旅行日などの業務判定は日本時間の日付で行い、現在時刻は注入された Clock から取る。 */
public final class BusinessTime {

    public static final ZoneId JST = ZoneId.of("Asia/Tokyo");

    private BusinessTime() {
    }

    public static Clock systemClock() {
        return Clock.system(JST);
    }

    /** 業務日付（日本時間の今日）。システム時刻は直接参照せず、Clock から取る。 */
    public static LocalDate today(Clock clock) {
        return clock.instant().atZone(JST).toLocalDate();
    }
}
