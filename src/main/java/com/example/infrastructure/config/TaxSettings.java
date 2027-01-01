package com.example.infrastructure.config;

import com.example.domain.reservation.TaxRates;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.tax")
public record TaxSettings(List<TaxRates.Rate> rates) {
}
