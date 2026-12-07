package com.example.application.log;

import com.example.domain.log.LogLevel;
import com.example.domain.log.MonitoredEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 共通ロガー（S-13-001/D-10004・D-10009）。1行に 日時・レベル・イベントID・相関ID・機能ID・結果・所要時間 を key=value で出す。
 * 業務の値を自由に載せる口は持たない（メール・住所・電話・氏名・認証情報・カード情報を平文で出さないため）。
 * 値に含まれる改行・制御文字は置き換え、ログの行を偽造されないようにする。
 */
public final class AppLogger {

    private final LogSink sink;
    private final Clock clock;

    public AppLogger(LogSink sink, Clock clock) {
        this.sink = sink;
        this.clock = clock;
    }

    public void log(LogLevel level, String eventId, String correlationId, String functionId, String result,
                    Duration elapsed) {
        String line = "time=" + DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(OffsetDateTime.now(clock))
            + " level=" + level
            + " eventId=" + clean(eventId)
            + " correlationId=" + clean(correlationId)
            + " functionId=" + clean(functionId)
            + " result=" + clean(result)
            + " elapsedMs=" + (elapsed == null ? 0 : elapsed.toMillis());
        sink.write(level, line);
    }

    /** 監視対象のイベント。レベルはイベントごとに決まっている。 */
    public void monitored(MonitoredEvent event, String correlationId, String functionId, String result,
                          Duration elapsed) {
        log(event.level(), event.name(), correlationId, functionId, result, elapsed);
    }

    private static String clean(String value) {
        if (value == null || value.isEmpty()) {
            return "-";
        }
        StringBuilder out = new StringBuilder(value.length());
        value.codePoints().forEach(c -> out.appendCodePoint(Character.isISOControl(c) || c == ' ' ? '_' : c));
        return out.toString();
    }
}
