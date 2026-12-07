package com.example.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.message.MessageId;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** ソースを読んで確かめる決まり。失敗メッセージに、どのファイルのどこが違うかを出す。 */
@DisplayName("ソースの決まり（S-13・S-14）")
class SourceRulesTest {

    private static final Path MAIN_JAVA = Path.of("src/main/java");
    private static final Path MESSAGE_ID = MAIN_JAVA.resolve("com/example/domain/message/MessageId.java");
    private static final Pattern JDBC_CALL =
        Pattern.compile("\\b(?:jdbc|jdbcTemplate)\\s*\\.\\s*(?:query|queryForObject|queryForList|update|execute)\\s*\\(\\s*([^\\s])");

    private static List<Path> javaFiles() throws IOException {
        try (Stream<Path> s = Files.walk(MAIN_JAVA)) {
            return s.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }

    @Test
    @Tag("S-13-001/D-03011/1")
    @DisplayName("メッセージの文言とIDは MessageId だけに書く")
    void messagesDefinedOnlyInMessageId() throws IOException {
        for (Path file : javaFiles()) {
            if (file.equals(MESSAGE_ID)) {
                continue;
            }
            String source = Files.readString(file);
            for (MessageId m : MessageId.values()) {
                String firstSentence = m.text().substring(0, Math.min(m.text().length(), 12));
                assertThat(source).as("%s に %s の文言が重複しています。MessageId.%s を使ってください", file, m.id(), m.name())
                    .doesNotContain(firstSentence).doesNotContain("\"" + m.id() + "\"");
            }
        }
    }

    @Test
    @Tag("S-14-001/D-11005/1")
    @DisplayName("SQL は文字列リテラルで書き、値は ? で渡す（変数の連結をしない）")
    void sqlIsParameterized() throws IOException {
        Pattern concatenatedVariable = Pattern.compile("\"\\s*\\+\\s*[a-z_(]");
        for (Path file : javaFiles()) {
            String source = Files.readString(file);
            var m = JDBC_CALL.matcher(source);
            while (m.find()) {
                String first = m.group(1);
                // 許可リスト（enum から作る）の sql(key) は JdbcRowLocker だけに許す
                if (file.getFileName().toString().equals("JdbcRowLocker.java")) {
                    continue;
                }
                assertThat(first).as("%s の SQL が文字列リテラルで始まっていません", file).isEqualTo("\"");
            }
            if (!file.getFileName().toString().equals("JdbcRowLocker.java")
                && source.contains("jdbc.")) {
                assertThat(concatenatedVariable.matcher(source).find())
                    .as("%s で SQL に変数を連結していないか確かめてください", file).isFalse();
            }
        }
    }

    @Test
    @Tag("S-14-001/D-11005/1")
    @DisplayName("動的な表名・列名は許可リスト（enum）から選ぶ")
    void dynamicIdentifiersFromAllowList() throws IOException {
        String locker = Files.readString(MAIN_JAVA.resolve("com/example/infrastructure/tx/JdbcRowLocker.java"));
        assertThat(locker).contains("switch (key.target())");
        assertThat(locker).doesNotContain("key.id() +").doesNotContain("+ key.id()");
    }

    @Test
    @Tag("S-14-001/D-11007/1")
    @DisplayName("秘密値は環境変数から受け取り、設定ファイルに既定値を書かない")
    void secretsNotInSource() throws IOException {
        String yml = Files.readString(Path.of("src/main/resources/application.yml"));
        assertThat(yml).contains("password: ${DB_PASSWORD:}").contains("csrf-secret: ${CSRF_SECRET}");
        Pattern literalSecret = Pattern.compile("(?i)(password|secret|api[-_]?key|token)\\s*[:=]\\s*[\"']?[A-Za-z0-9+/]{8,}");
        for (String line : yml.split("\n")) {
            assertThat(literalSecret.matcher(line).find()).as("設定に秘密値を直接書いています: %s", line).isFalse();
        }
        Pattern literalInJava = Pattern.compile("(?i)(password|secret|apiKey|token)\\w*\\s*=\\s*\"[^\"]{4,}\"");
        for (Path file : javaFiles()) {
            for (String line : Files.readString(file).split("\n")) {
                assertThat(literalInJava.matcher(line).find()).as("%s に秘密値の直書きがあります: %s", file, line).isFalse();
            }
        }
    }
                assertThat(Arrays.asList(line.toLowerCase().contains("password = \"") ? "x" : ""))
                    .as("%s に秘密値の直書きがあります: %s", file, line).containsExactly("");
            }
        }
    }

    @Test
    @Tag("S-14-001/D-11010/1")
    @DisplayName("依存ライブラリは版を固定する（範囲指定・LATEST・RELEASE・SNAPSHOT を使わない）")
    void dependenciesPinned() throws IOException {
        String pom = Files.readString(Path.of("pom.xml"));
        assertThat(pom).doesNotContain("LATEST").doesNotContain("<version>RELEASE")
            .doesNotContainPattern("<version>[\\[(]");
        assertThat(pom).containsPattern("<artifactId>spring-boot-starter-parent</artifactId>\\s*<version>\\d+\\.\\d+\\.\\d+</version>");
    }

    @Test
    @Tag("S-14-001/D-11009/1")
    @DisplayName("カード番号・有効期限・セキュリティコード・決済トークンの列をDBに持たない")
    void noCardDataColumns() throws IOException {
        try (Stream<Path> s = Files.walk(Path.of("db/schema"))) {
            for (Path ddl : s.filter(p -> p.toString().endsWith(".sql")).toList()) {
                String sql = Files.readString(ddl).toLowerCase();
                String columns = sql.lines().filter(l -> l.matches("^\\s+[a-z_]+\\s+.*")).reduce("", (a, b) -> a + b + "\n");
                assertThat(columns).as("%s", ddl)
                    .doesNotContainPattern("(?m)^\\s+(card_number|card_no|expiry\\w*|security_code|cvv|cvc|payment_token|card_token)\\s");
            }
        }
    }
}
