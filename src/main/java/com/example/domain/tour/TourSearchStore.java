package com.example.domain.tour;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TourSearchStore {

    List<String> destinations();

    TourSearchPage search(TourSearchCriteria criteria, LocalDate earliestBookableDeparture);

    Optional<TourDetail> detail(long tourId, LocalDate departureFrom, LocalDate departureTo, int page);
}
