package com.example.infrastructure.tour;

import com.example.domain.code.DepartureStatus;
import com.example.domain.code.TourType;
import com.example.domain.reservation.TaxRates;
import com.example.domain.tour.DepartureInfo;
import com.example.domain.tour.TourDetail;
import com.example.domain.tour.TourSearchCriteria;
import com.example.domain.tour.TourSearchPage;
import com.example.domain.tour.TourSearchResult;
import com.example.domain.tour.TourSearchStore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcTourSearchStore implements TourSearchStore {

    private final NamedParameterJdbcTemplate jdbc;
    private final TaxRates taxRates;

    public JdbcTourSearchStore(NamedParameterJdbcTemplate jdbc, TaxRates taxRates) {
        this.jdbc = jdbc;
        this.taxRates = taxRates;
    }

    @Override
    public List<String> destinations() {
        return jdbc.getJdbcTemplate().queryForList(
            "SELECT DISTINCT destination FROM tour ORDER BY destination", String.class);
    }

    @Override
    public TourSearchPage search(TourSearchCriteria criteria, LocalDate earliestBookableDeparture) {
        MapSqlParameterSource parameters = parameters(criteria, earliestBookableDeparture);
        var rates = taxRates.entries();
        parameters.addValue("taxStarts", rates.stream().map(rate -> rate.startDate().toString())
                .collect(Collectors.joining(",")))
            .addValue("taxRates", rates.stream().map(rate -> rate.rate().toPlainString())
                .collect(Collectors.joining(",")));
        long totalCount = jdbc.queryForObject("""
            SELECT COUNT(DISTINCT t.tour_id)
            FROM tour t
            JOIN departure d ON d.tour_id = t.tour_id
            JOIN LATERAL (
                SELECT CAST(rate AS NUMERIC) AS rate
                FROM unnest(string_to_array(:taxStarts, ','), string_to_array(:taxRates, ','))
                    AS rates(start_date, rate)
                WHERE CAST(start_date AS DATE) <= d.departure_date
                ORDER BY CAST(start_date AS DATE) DESC
                LIMIT 1
            ) tax ON TRUE
            WHERE d.departure_date >= :earliestBookableDeparture
              AND d.status IN (:departureStatuses)
              AND d.remaining_seats >= :requiredSeats
              AND (:hasDestinations = FALSE OR t.destination IN (:destinations))
              AND (:hasDepartureFrom = FALSE OR d.departure_date >= :departureFrom)
              AND (:hasDepartureTo = FALSE OR d.departure_date <= :departureTo)
              AND (:hasTourType = FALSE OR t.tour_type = :tourType)
              AND (:hasMaximumAdultPrice = FALSE
                   OR FLOOR(d.adult_price * (1 + tax.rate)) <= :maximumAdultPrice)
            """, parameters, Long.class);
        parameters.addValue("pageSize", TourSearchCriteria.PAGE_SIZE)
            .addValue("offset", (long) criteria.page() * TourSearchCriteria.PAGE_SIZE)
            .addValue("sortOrder", criteria.sortOrder().name());
        Map<Long, SearchResultBuilder> results = new LinkedHashMap<>();
        jdbc.query("""
            WITH matching AS (
                SELECT t.tour_id, t.tour_name, t.destination, t.days, t.tour_type,
                       d.departure_id, d.departure_date, d.adult_price, d.child_price,
                       d.remaining_seats, d.status,
                       FLOOR(d.adult_price * (1 + tax.rate)) AS inclusive_adult_price
                FROM tour t
                JOIN departure d ON d.tour_id = t.tour_id
                JOIN LATERAL (
                    SELECT CAST(rate AS NUMERIC) AS rate
                    FROM unnest(string_to_array(:taxStarts, ','), string_to_array(:taxRates, ','))
                        AS rates(start_date, rate)
                    WHERE CAST(start_date AS DATE) <= d.departure_date
                    ORDER BY CAST(start_date AS DATE) DESC
                    LIMIT 1
                ) tax ON TRUE
                WHERE d.departure_date >= :earliestBookableDeparture
                  AND d.status IN (:departureStatuses)
                  AND d.remaining_seats >= :requiredSeats
                  AND (:hasDestinations = FALSE OR t.destination IN (:destinations))
                  AND (:hasDepartureFrom = FALSE OR d.departure_date >= :departureFrom)
                  AND (:hasDepartureTo = FALSE OR d.departure_date <= :departureTo)
                  AND (:hasTourType = FALSE OR t.tour_type = :tourType)
                  AND (:hasMaximumAdultPrice = FALSE
                       OR FLOOR(d.adult_price * (1 + tax.rate)) <= :maximumAdultPrice)
            ),
            summaries AS (
                SELECT tour_id, tour_name, destination, days, tour_type,
                       MIN(inclusive_adult_price) AS lowest_adult_price,
                       MIN(departure_date) AS earliest_departure,
                       COUNT(*) AS matching_departure_count
                FROM matching
                GROUP BY tour_id, tour_name, destination, days, tour_type
            ),
            page AS (
                SELECT summaries.*,
                       ROW_NUMBER() OVER (
                           ORDER BY CASE WHEN :sortOrder = 'DEPARTURE_DATE' THEN earliest_departure END,
                                    CASE WHEN :sortOrder = 'PRICE' THEN lowest_adult_price END,
                                    tour_id
                       ) AS page_order
                FROM summaries
                ORDER BY CASE WHEN :sortOrder = 'DEPARTURE_DATE' THEN earliest_departure END,
                         CASE WHEN :sortOrder = 'PRICE' THEN lowest_adult_price END,
                         tour_id
                LIMIT :pageSize OFFSET :offset
            )
            SELECT page.tour_id, page.tour_name, page.destination, page.days, page.tour_type,
                   page.lowest_adult_price, page.earliest_departure, page.matching_departure_count,
                   matching.departure_id, matching.departure_date, matching.adult_price,
                   matching.child_price, matching.remaining_seats, matching.status
            FROM page
            JOIN matching ON matching.tour_id = page.tour_id
            ORDER BY page.page_order, matching.departure_date, matching.departure_id
            """, parameters, result -> {
            long tourId = result.getLong("tour_id");
            SearchResultBuilder builder = results.get(tourId);
            if (builder == null) {
                builder = new SearchResultBuilder(result);
                results.put(tourId, builder);
            }
            builder.departures.add(departure(result));
        });
        List<TourSearchResult> tours = results.values().stream().map(SearchResultBuilder::build).toList();
        return new TourSearchPage(tours, totalCount, criteria.page());
    }

    @Override
    public Optional<TourDetail> detail(long tourId, LocalDate departureFrom, LocalDate departureTo, int page) {
        List<TourRow> tours = jdbc.getJdbcTemplate().query("""
            SELECT tour_id, tour_name, destination, days, tour_type, itinerary, inclusions
            FROM tour
            WHERE tour_id = ?
            """, (result, row) -> new TourRow(result), tourId);
        if (tours.isEmpty()) {
            return Optional.empty();
        }

        MapSqlParameterSource parameters = new MapSqlParameterSource()
            .addValue("tourId", tourId)
            .addValue("hasDepartureFrom", departureFrom != null)
            .addValue("departureFrom", departureFrom == null ? LocalDate.of(1, 1, 1) : departureFrom)
            .addValue("hasDepartureTo", departureTo != null)
            .addValue("departureTo", departureTo == null ? LocalDate.of(9999, 12, 31) : departureTo);
        Long totalCount = jdbc.queryForObject("""
            SELECT COUNT(*)
            FROM departure
            WHERE tour_id = :tourId
              AND (:hasDepartureFrom = FALSE OR departure_date >= :departureFrom)
              AND (:hasDepartureTo = FALSE OR departure_date <= :departureTo)
            """, parameters, Long.class);
        parameters.addValue("pageSize", TourSearchCriteria.PAGE_SIZE)
            .addValue("offset", (long) page * TourSearchCriteria.PAGE_SIZE);
        List<DepartureInfo> departures = jdbc.query("""
            SELECT departure_id, departure_date, adult_price, child_price, remaining_seats, status
            FROM departure
            WHERE tour_id = :tourId
              AND (:hasDepartureFrom = FALSE OR departure_date >= :departureFrom)
              AND (:hasDepartureTo = FALSE OR departure_date <= :departureTo)
            ORDER BY departure_date, departure_id
            LIMIT :pageSize OFFSET :offset
            """, parameters, (result, row) -> departure(result));

        TourRow tour = tours.getFirst();
        return Optional.of(new TourDetail(tour.tourId(), tour.tourName(), tour.destination(), tour.days(),
            TourType.valueOf(tour.tourType()), tour.itinerary(), tour.inclusions(), departures, totalCount, page));
    }

    private static MapSqlParameterSource parameters(TourSearchCriteria criteria, LocalDate earliest) {
        MapSqlParameterSource parameters = new MapSqlParameterSource()
            .addValue("earliestBookableDeparture", earliest)
            .addValue("departureStatuses", List.of(
                DepartureStatus.RECRUITING.code(), DepartureStatus.CONFIRMED.code()))
            .addValue("requiredSeats", criteria.requiredSeats())
            .addValue("hasDestinations", !criteria.destinations().isEmpty())
            .addValue("destinations", criteria.destinations().isEmpty() ? List.of("") : criteria.destinations())
            .addValue("hasDepartureFrom", criteria.departureFrom() != null)
            .addValue("departureFrom",
                criteria.departureFrom() == null ? LocalDate.of(1, 1, 1) : criteria.departureFrom())
            .addValue("hasDepartureTo", criteria.departureTo() != null)
            .addValue("departureTo",
                criteria.departureTo() == null ? LocalDate.of(9999, 12, 31) : criteria.departureTo())
            .addValue("hasTourType", criteria.tourType() != null)
            .addValue("tourType", criteria.tourType() == null ? TourType.OVERNIGHT.name() : criteria.tourType().name())
            .addValue("hasMaximumAdultPrice", criteria.maximumAdultPrice() != null)
            .addValue("maximumAdultPrice",
                criteria.maximumAdultPrice() == null ? Integer.MAX_VALUE : criteria.maximumAdultPrice());
        return parameters;
    }

    private static DepartureInfo departure(ResultSet result) throws SQLException {
        return new DepartureInfo(result.getLong("departure_id"), result.getDate("departure_date").toLocalDate(),
            result.getInt("adult_price"), result.getInt("child_price"), result.getInt("remaining_seats"),
            DepartureStatus.valueOf(result.getString("status")));
    }

    private static final class SearchResultBuilder {

        private final long tourId;
        private final String tourName;
        private final String destination;
        private final short days;
        private final TourType tourType;
        private final int lowestAdultPrice;
        private final LocalDate earliestDeparture;
        private final long matchingDepartureCount;
        private final List<DepartureInfo> departures = new ArrayList<>();

        private SearchResultBuilder(ResultSet result) throws SQLException {
            tourId = result.getLong("tour_id");
            tourName = result.getString("tour_name");
            destination = result.getString("destination");
            days = result.getShort("days");
            tourType = TourType.valueOf(result.getString("tour_type"));
            lowestAdultPrice = result.getInt("lowest_adult_price");
            earliestDeparture = result.getDate("earliest_departure").toLocalDate();
            matchingDepartureCount = result.getLong("matching_departure_count");
        }

        private TourSearchResult build() {
            return new TourSearchResult(tourId, tourName, destination, days, tourType, lowestAdultPrice,
                earliestDeparture, matchingDepartureCount, departures);
        }
    }

    private record TourRow(long tourId, String tourName, String destination, short days, String tourType,
                          String itinerary, String inclusions) {

        private TourRow(ResultSet result) throws SQLException {
            this(result.getLong("tour_id"), result.getString("tour_name"), result.getString("destination"),
                result.getShort("days"), result.getString("tour_type"), result.getString("itinerary"),
                result.getString("inclusions"));
        }
    }
}
