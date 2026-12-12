package com.example.infrastructure.web.tour;

import com.example.domain.tour.TourSearchResult;
import java.time.format.DateTimeFormatter;
import java.util.List;

public record TourSearchResultView(
    long tourId,
    String tourName,
    String destination,
    short days,
    String tourType,
    int lowestAdultPrice,
    String earliestDeparture,
    long matchingDepartureCount,
    List<String> departureDates) {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy年MM月dd日");

    public TourSearchResultView {
        departureDates = List.copyOf(departureDates);
    }

    public static TourSearchResultView from(TourSearchResult result) {
        return new TourSearchResultView(result.tourId(), result.tourName(), result.destination(), result.days(),
            result.tourType().label(), result.lowestAdultPrice(), format(result.earliestDeparture()),
            result.matchingDepartureCount(),
            result.departures().stream().map(departure -> format(departure.departureDate())).toList());
    }

    static String format(java.time.LocalDate date) {
        return date.format(DATE_FORMAT);
    }
}
