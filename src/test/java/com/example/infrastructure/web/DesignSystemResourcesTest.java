package com.example.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;

@DisplayName("デザインシステムの CSS の配り方")
class DesignSystemResourcesTest {

    @ParameterizedTest
    @Tag("S-12-001/D-02017/1")
    @ValueSource(strings = {"tokens.css", "components.css"})
    @DisplayName("docs/design-system/ の CSS が、写しを増やさずにビルドで static/design-system/ に入り、中身が同じ")
    void cssIsPackagedFromTheDesignSystemCopy(String name) throws IOException {
        ClassPathResource packaged = new ClassPathResource("static/design-system/" + name);
        assertThat(packaged.exists()).isTrue();
        String source = Files.readString(Path.of("docs/design-system", name), StandardCharsets.UTF_8);
        assertThat(packaged.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(source);
    }
}
