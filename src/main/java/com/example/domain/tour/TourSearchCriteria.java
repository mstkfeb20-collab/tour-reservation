package com.example.domain.tour;

import com.example.domain.code.TourType;
import com.example.domain.input.ErrorSummary;
import com.example.domain.input.ErrorSummary.FieldError;
import com.example.domain.input.InputNormalizer;
import com.example.domain.input.WholeNumberInput;
import com.example.domain.message.MessageId;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

public record TourSearchCriteria(
    List<String> destinations,
    LocalDate departureFrom,
    LocalDate departureTo,
    int adultCount,
    int childCount,
    TourType tourType,
    Integer maximumAdultPrice,
    SortOrder sortOrder,
    int page) {

    public static final int PAGE_SIZE = 20;

    public TourSearchCriteria {
        destinations = List.copyOf(destinations);
    }

    public static Validation validate(TourSearchInput input, LocalDate today, int maxPartySize) {
        List<FieldError> errors = new ArrayList<>();
        List<String> destinations = new ArrayList<>();
        for (String destination : input.destinations()) {
            var normalized = InputNormalizer.strippedText(destination);
            if (normalized.isEmpty() || normalized.get().length() > 20 || normalized.get().isEmpty()) {
                errors.add(error("destinations"));
            } else if (!destinations.contains(normalized.get())) {
                destinations.add(normalized.get());
            }
        }

        LocalDate from = parseDate(input.departureFrom(), "departureFrom", today, errors);
        LocalDate to = parseDate(input.departureTo(), "departureTo", today, errors);
        if (from != null && to != null && from.isAfter(to)) {
            errors.add(error("departureTo"));
        }

        int adults = parseCount(input.adultCount(), 1, "adultCount", errors, maxPartySize);
        int children = parseCount(input.childCount(), 0, "childCount", errors, maxPartySize);
        TourType type = parseTourType(input.tourType(), errors);
        Integer maximumAdultPrice = parseMaximumAdultPrice(input.maximumAdultPrice(), errors);
        SortOrder sortOrder = parseSortOrder(input.sortOrder(), errors);
        int page = parsePage(input.page(), errors);

        if (!errors.isEmpty()) {
            return new Validation(null, new ErrorSummary(errors));
        }
        return new Validation(new TourSearchCriteria(destinations, from, to, adults, children, type,
            maximumAdultPrice, sortOrder, page), ErrorSummary.none());
    }

    public int requiredSeats() {
        return adultCount + childCount;
    }

    private static LocalDate parseDate(String value, String field, LocalDate today, List<FieldError> errors) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            errors.add(error(field));
            return null;
        }
        try {
            LocalDate date = LocalDate.parse(value);
            if (date.isBefore(today)) {
                errors.add(error(field));
                return null;
            }
            return date;
        } catch (DateTimeParseException exception) {
            errors.add(error(field));
            return null;
        }
    }

    private static int parseCount(String value, int defaultValue, String field, List<FieldError> errors,
                                  int maxPartySize) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        var parsed = WholeNumberInput.parse(value);
        if (parsed.isEmpty() || parsed.getAsLong() > maxPartySize) {
            errors.add(error(field));
            return defaultValue;
        }
        return (int) parsed.getAsLong();
    }

    private static TourType parseTourType(String value, List<FieldError> errors) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return TourType.valueOf(value);
        } catch (IllegalArgumentException exception) {
            errors.add(error("tourType"));
            return null;
        }
    }

    private static Integer parseMaximumAdultPrice(String value, List<FieldError> errors) {
        if (value == null || value.isBlank()) {
            return null;
        }
        var parsed = WholeNumberInput.parse(value);
        if (parsed.isEmpty() || parsed.getAsLong() > 999_999_999) {
            errors.add(error("maximumAdultPrice"));
            return null;
        }
        return parsed.getAsLong() == 0 ? null : (int) parsed.getAsLong();
    }

    private static SortOrder parseSortOrder(String value, List<FieldError> errors) {
        if (value == null || value.isBlank()) {
            return SortOrder.DEPARTURE_DATE;
        }
        try {
            return SortOrder.valueOf(value);
        } catch (IllegalArgumentException exception) {
            errors.add(error("sortOrder"));
            return SortOrder.DEPARTURE_DATE;
        }
    }

    private static int parsePage(String value, List<FieldError> errors) {
        if (value == null || value.isBlank()) {
            return 0;
        }
        var parsed = WholeNumberInput.parse(value);
        if (parsed.isEmpty() || parsed.getAsLong() > Integer.MAX_VALUE / PAGE_SIZE) {
            errors.add(error("page"));
            return 0;
        }
        return (int) parsed.getAsLong();
    }

    private static FieldError error(String field) {
        return new FieldError(field, MessageId.E_00001);
    }

    public enum SortOrder {
        DEPARTURE_DATE,
        PRICE
    }

    public record Validation(TourSearchCriteria criteria, ErrorSummary errors) {
        public boolean isValid() {
            return criteria != null;
        }
    }
}
