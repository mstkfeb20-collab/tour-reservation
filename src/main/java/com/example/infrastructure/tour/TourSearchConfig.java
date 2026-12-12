package com.example.infrastructure.tour;

import com.example.application.tour.TourSearch;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.tour.TourSearchStore;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TourSearchConfig {

    @Bean
    public TourSearch tourSearch(TourSearchStore store, Clock clock, ReservationParameters parameters) {
        return new TourSearch(store, clock, parameters);
    }
}
