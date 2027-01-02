package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.reservation.TaxRates;
import com.example.infrastructure.config.FoundationConfig;
import com.example.infrastructure.config.TaxSettings;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

@Tag("REQ-22006")
@DisplayName("税率表の起動時検証")
class TaxConfigurationTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner().withUserConfiguration(Config.class);

    @Test
    @DisplayName("application.yml の税率表を読み込む")
    void bindsApplicationRates() throws Exception {
        var source = new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"));
        context.withInitializer(app -> source.forEach(app.getEnvironment().getPropertySources()::addLast))
            .run(app -> {
                assertThat(app).hasNotFailed();
                assertThat(app.getBean(TaxRates.class).forDeparture(LocalDate.of(2027, 1, 1)))
                    .isEqualByComparingTo("0.10");
            });
    }

    @Test
    @Tag("S-26-006/D-15003/8")
    @DisplayName("開始日の重複や対象日を含まない設定では起動しない")
    void invalidConfigurationStopsStartup() {
        context.withPropertyValues("app.tax.rates[0].start-date=2026-01-01", "app.tax.rates[0].rate=0.1",
                "app.tax.rates[1].start-date=2026-01-01", "app.tax.rates[1].rate=0.2")
            .run(app -> assertThat(app).hasFailed());
        context.withPropertyValues("app.tax.rates[0].start-date=2028-01-01", "app.tax.rates[0].rate=0.1")
            .run(app -> assertThat(app).hasFailed());
        context.run(app -> assertThat(app).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(TaxSettings.class)
    static class Config {
        @Bean
        TaxRates taxRates(TaxSettings settings) {
            return new FoundationConfig().taxRates(settings,
                Clock.fixed(Instant.parse("2027-01-01T00:00:00Z"), ZoneOffset.UTC));
        }
    }
}
