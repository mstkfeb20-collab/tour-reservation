package com.example.domain.tour;

import com.example.domain.code.TourType;
import java.time.LocalDate;
import java.util.List;

public record TourSearchResult(
    long tourId,
    String tourName,
    String destination,
    short days,
    TourType tourType,
    int lowestAdultPrice,
    LocalDate earliestDeparture,
    long matchingDepartureCount,
    List<DepartureInfo> departures) {

    public TourSearchResult {
        departures = List.copyOf(departures);
    }
}
