package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class ReservationSettingsConsistencyTest {

    @Test
    @Tag("S-26-006/D-15001/21")
    @DisplayName("設定の人数上限と仮押さえ・予約のDDL制約を揃える")
    void partyLimitMatchesReservationConstraints() throws Exception {
        String configuration = Files.readString(Path.of("src/main/resources/application.yml"));
        int configuredLimit = settingLimit(configuration);
        String reservation = Files.readString(Path.of("db/schema/reservation.sql"));
        String hold = Files.readString(Path.of("db/schema/reservation_hold.sql"));

        assertThat(constraintLimit(reservation, "adult_count\\s*\\+\\s*child_count\\s*<=\\s*(\\d+)"))
            .isEqualTo(configuredLimit);
        assertThat(constraintLimit(hold,
            "adult_seats\\s*\\+\\s*child_seats\\s*<=\\s*(\\d+)")).isEqualTo(configuredLimit);
        assertThat(constraintLimit(reservation, "adult_count\\s+BETWEEN\\s+1\\s+AND\\s+(\\d+)"))
            .isEqualTo(configuredLimit);
    }

    private static int settingLimit(String configuration) {
        var matcher = Pattern.compile("(?m)^\\s+max-party-size:\\s+\\$\\{[^:}]+:(\\d+)}$")
            .matcher(configuration);
        assertThat(matcher.find()).isTrue();
        return Integer.parseInt(matcher.group(1));
    }

    private static int constraintLimit(String schema, String expression) {
        var matcher = Pattern.compile(expression, Pattern.CASE_INSENSITIVE).matcher(schema);
        assertThat(matcher.find()).isTrue();
        return Integer.parseInt(matcher.group(1));
    }
}
