package com.example.infrastructure.tour;

import com.example.domain.code.DepartureStatus;
import com.example.domain.code.TourType;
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
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcTourSearchStore implements TourSearchStore {

    private static final String MATCHING_DEPARTURES = """
        FROM tour t
        JOIN departure d ON d.tour_id = t.tour_id
        WHERE d.departure_date >= :earliestBookableDeparture
          AND d.status IN ('RECRUITING', 'CONFIRMED')
          AND d.remaining_seats >= :requiredSeats
        """;

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcTourSearchStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<String> destinations() {
        return jdbc.getJdbcTemplate().queryForList(
            "SELECT DISTINCT destination FROM tour ORDER BY destination", String.class);
    }

    @Override
    public TourSearchPage search(TourSearchCriteria criteria, LocalDate earliestBookableDeparture) {
        MapSqlParameterSource parameters = parameters(criteria, earliestBookableDeparture);
        long totalCount = jdbc.queryForObject("""
            SELECT COUNT(DISTINCT t.tour_id)
            """ + filters(criteria), parameters, Long.class);

        String sortColumn = switch (criteria.sortOrder()) {
            case DEPARTURE_DATE -> "earliest_departure";
            case PRICE -> "lowest_adult_price";
        };
        parameters.addValue("pageSize", TourSearchCriteria.PAGE_SIZE)
            .addValue("offset", (long) criteria.page() * TourSearchCriteria.PAGE_SIZE);
        String sql = """
            WITH matching AS (
                SELECT t.tour_id, t.tour_name, t.destination, t.days, t.tour_type,
                       d.departure_id, d.departure_date, d.adult_price, d.child_price,
                       d.remaining_seats, d.status
                """ + filters(criteria) + """
            ),
            summaries AS (
                SELECT tour_id, tour_name, destination, days, tour_type,
                       MIN(adult_price) AS lowest_adult_price,
                       MIN(departure_date) AS earliest_departure,
                       COUNT(*) AS matching_departure_count
                FROM matching
                GROUP BY tour_id, tour_name, destination, days, tour_type
            ),
            page AS (
                SELECT summaries.*,
                       ROW_NUMBER() OVER (ORDER BY %s, tour_id) AS page_order
                FROM summaries
                ORDER BY %s, tour_id
                LIMIT :pageSize OFFSET :offset
            )
            SELECT page.tour_id, page.tour_name, page.destination, page.days, page.tour_type,
                   page.lowest_adult_price, page.earliest_departure, page.matching_departure_count,
                   matching.departure_id, matching.departure_date, matching.adult_price,
                   matching.child_price, matching.remaining_seats, matching.status
            FROM page
            JOIN matching ON matching.tour_id = page.tour_id
            ORDER BY page.page_order, matching.departure_date, matching.departure_id
            """.formatted(sortColumn, sortColumn);

        Map<Long, SearchResultBuilder> results = new LinkedHashMap<>();
        jdbc.query(sql, parameters, result -> {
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
            .addValue("tourId", tourId);
        StringBuilder dateFilter = new StringBuilder();
        if (departureFrom != null) {
            dateFilter.append(" AND departure_date >= :departureFrom");
            parameters.addValue("departureFrom", departureFrom);
        }
        if (departureTo != null) {
            dateFilter.append(" AND departure_date <= :departureTo");
            parameters.addValue("departureTo", departureTo);
        }
        dateFilter.append(' ');
        Long totalCount = jdbc.queryForObject("""
            SELECT COUNT(*)
            FROM departure
            WHERE tour_id = :tourId
            """ + dateFilter, parameters, Long.class);
        parameters.addValue("pageSize", TourSearchCriteria.PAGE_SIZE)
            .addValue("offset", (long) page * TourSearchCriteria.PAGE_SIZE);
        List<DepartureInfo> departures = jdbc.query("""
            SELECT departure_id, departure_date, adult_price, child_price, remaining_seats, status
            FROM departure
            WHERE tour_id = :tourId
            """ + dateFilter + """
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
            .addValue("requiredSeats", criteria.requiredSeats());
        if (!criteria.destinations().isEmpty()) {
            parameters.addValue("destinations", criteria.destinations());
        }
        if (criteria.departureFrom() != null) {
            parameters.addValue("departureFrom", criteria.departureFrom());
        }
        if (criteria.departureTo() != null) {
            parameters.addValue("departureTo", criteria.departureTo());
        }
        if (criteria.tourType() != null) {
            parameters.addValue("tourType", criteria.tourType().name());
        }
        if (criteria.maximumAdultPrice() != null) {
            parameters.addValue("maximumAdultPrice", criteria.maximumAdultPrice());
        }
        return parameters;
    }

    private static String filters(TourSearchCriteria criteria) {
        StringBuilder sql = new StringBuilder(MATCHING_DEPARTURES);
        if (!criteria.destinations().isEmpty()) {
            sql.append(" AND t.destination IN (:destinations)");
        }
        if (criteria.departureFrom() != null) {
            sql.append(" AND d.departure_date >= :departureFrom");
        }
        if (criteria.departureTo() != null) {
            sql.append(" AND d.departure_date <= :departureTo");
        }
        if (criteria.tourType() != null) {
            sql.append(" AND t.tour_type = :tourType");
        }
        if (criteria.maximumAdultPrice() != null) {
            sql.append(" AND d.adult_price <= :maximumAdultPrice");
        }
        return sql.toString();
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
