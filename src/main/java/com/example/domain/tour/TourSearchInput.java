package com.example.domain.tour;

import java.util.List;

public record TourSearchInput(
    List<String> destinations,
    String departureFrom,
    String departureTo,
    String adultCount,
    String childCount,
    String tourType,
    String maximumAdultPrice,
    String sortOrder,
    String page) {

    public TourSearchInput {
        destinations = destinations == null ? List.of() : List.copyOf(destinations);
    }

    public static TourSearchInput blank() {
        return new TourSearchInput(List.of(), "", "", "", "", "", "", "", "");
    }
}
