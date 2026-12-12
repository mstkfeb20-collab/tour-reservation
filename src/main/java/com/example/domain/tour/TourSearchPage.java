package com.example.domain.tour;

import java.util.List;

public record TourSearchPage(List<TourSearchResult> tours, long totalCount, int page) {

    public TourSearchPage {
        tours = List.copyOf(tours);
    }

    public int pageCount() {
        return (int) ((totalCount + TourSearchCriteria.PAGE_SIZE - 1) / TourSearchCriteria.PAGE_SIZE);
    }
}
