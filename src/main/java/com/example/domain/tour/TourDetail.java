package com.example.domain.tour;

import com.example.domain.code.TourType;
import java.util.List;

public record TourDetail(
    long tourId,
    String tourName,
    String destination,
    short days,
    TourType tourType,
    String itinerary,
    String inclusions,
    List<DepartureInfo> departures,
    long totalDepartureCount,
    int page) {

    public TourDetail {
        departures = List.copyOf(departures);
    }

    public int pageCount() {
        return (int) ((totalDepartureCount + TourSearchCriteria.PAGE_SIZE - 1) / TourSearchCriteria.PAGE_SIZE);
    }
}
