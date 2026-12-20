package com.example.application.tour;

import com.example.domain.reservation.ReservationParameters;
import com.example.domain.time.BusinessTime;
import com.example.domain.tour.TourDetail;
import com.example.domain.tour.TourSearchCriteria;
import com.example.domain.tour.TourSearchInput;
import com.example.domain.tour.TourSearchPage;
import com.example.domain.tour.TourSearchStore;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public class TourSearch {

    private final TourSearchStore store;
    private final Clock clock;
    private final ReservationParameters parameters;

    public TourSearch(TourSearchStore store, Clock clock, ReservationParameters parameters) {
        this.store = store;
        this.clock = clock;
        this.parameters = parameters;
    }

    public LocalDate today() {
        return BusinessTime.today(clock);
    }

    public int bookingDaysBeforeDeparture() {
        return parameters.bookingDaysBeforeDeparture();
    }

    public TourSearchCriteria.Validation validate(TourSearchInput input) {
        return TourSearchCriteria.validate(input, today(), parameters.maxPartySize());
    }

    public int maxPartySize() {
        return parameters.maxPartySize();
    }

    public List<String> destinations() {
        return store.destinations();
    }

    public TourSearchPage search(TourSearchCriteria criteria) {
        return store.search(criteria, today().plusDays(parameters.bookingDaysBeforeDeparture()));
    }

    public Optional<TourDetail> detail(long tourId, LocalDate departureFrom, LocalDate departureTo, int page) {
        return store.detail(tourId, departureFrom, departureTo, page);
    }
}
