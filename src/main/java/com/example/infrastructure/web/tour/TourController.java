package com.example.infrastructure.web.tour;

import static com.example.infrastructure.web.CacheHeaders.noStore;

import com.example.application.session.ReceptionTokens;
import com.example.application.reservation.ReservationActions;
import com.example.application.tour.TourSearch;
import com.example.domain.code.SessionEndReason;
import com.example.domain.code.TourType;
import com.example.domain.input.ErrorSummary;
import com.example.domain.input.WholeNumberInput;
import com.example.domain.reservation.TaxAmounts;
import com.example.domain.reservation.TaxRates;
import com.example.domain.tour.DepartureInfo;
import com.example.domain.tour.TourSearchInput;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class TourController {

    private static final String LOGOUT_ACTION = SessionEndReason.LOGOUT.code();

    private final TourSearch tours;
    private final VisitorSession visitors;
    private final ReceptionTokens receptionTokens;
    private final TaxRates taxRates;

    public TourController(TourSearch tours, VisitorSession visitors, ReceptionTokens receptionTokens,
                          TaxRates taxRates) {
        this.tours = tours;
        this.visitors = visitors;
        this.receptionTokens = receptionTokens;
        this.taxRates = taxRates;
    }

    @GetMapping("/tours")
    public String search(@RequestParam(name = "destinations", required = false) List<String> destinations,
                         @RequestParam(name = "departureFrom", required = false) String departureFrom,
                         @RequestParam(name = "departureTo", required = false) String departureTo,
                         @RequestParam(name = "adultCount", required = false) String adultCount,
                         @RequestParam(name = "childCount", required = false) String childCount,
                         @RequestParam(name = "tourType", required = false) String tourType,
                         @RequestParam(name = "maximumAdultPrice", required = false) String maximumAdultPrice,
                         @RequestParam(name = "sortOrder", required = false) String sortOrder,
                         @RequestParam(name = "page", required = false) String page,
                         HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        TourSearchInput input = displayDefaults(new TourSearchInput(destinations, departureFrom, departureTo,
            adultCount, childCount, tourType, maximumAdultPrice, sortOrder, page));
        var validation = tours.validate(input);
        addHeader(model, visitor);
        model.addAttribute("form", input);
        model.addAttribute("destinations", tours.destinations());
        model.addAttribute("tourTypes", TourType.values());
        model.addAttribute("today", tours.today());
        model.addAttribute("maxPartySize", tours.maxPartySize());
        model.addAttribute("errorHeadline", validation.errors().hasErrors() ? validation.errors().headline() : null);
        model.addAttribute("fieldErrors", fieldErrors(validation.errors()));
        model.addAttribute("errorSummary", validation.errors().errors().stream()
            .map(error -> label(error.fieldName()) + "：" + error.message().text()).toList());
        if (validation.isValid()) {
            var results = tours.search(validation.criteria());
            model.addAttribute("results", results);
            model.addAttribute("tourResults", results.tours().stream().map(TourSearchResultView::from).toList());
            model.addAttribute("page", results.page());
            model.addAttribute("pageCount", results.pageCount());
            long firstResult = (long) results.page() * 20 + 1;
            model.addAttribute("resultFirst", firstResult);
            model.addAttribute("resultLast",
                Math.min(firstResult + results.tours().size() - 1, results.totalCount()));
        } else {
            model.addAttribute("results", null);
            model.addAttribute("tourResults", List.of());
            model.addAttribute("page", 0);
            model.addAttribute("pageCount", 0);
            model.addAttribute("resultFirst", 0);
            model.addAttribute("resultLast", 0);
        }
        noStore(response);
        return "tour/search";
    }

    @GetMapping("/tours/{tourId}")
    public String detail(@PathVariable String tourId,
                         @RequestParam(name = "destinations", required = false) List<String> destinations,
                         @RequestParam(name = "departureFrom", required = false) String departureFrom,
                         @RequestParam(name = "departureTo", required = false) String departureTo,
                         @RequestParam(name = "adultCount", required = false) String adultCount,
                         @RequestParam(name = "childCount", required = false) String childCount,
                         @RequestParam(name = "tourType", required = false) String tourType,
                         @RequestParam(name = "maximumAdultPrice", required = false) String maximumAdultPrice,
                         @RequestParam(name = "sortOrder", required = false) String sortOrder,
                         @RequestParam(name = "page", required = false) String page,
                         @RequestParam(name = "departurePage", required = false) String departurePage,
                         HttpServletRequest request, HttpServletResponse response, Model model) {
        long id = parseTourId(tourId);
        TourSearchInput input = displayDefaults(new TourSearchInput(destinations, departureFrom, departureTo,
            adultCount, childCount, tourType, maximumAdultPrice, sortOrder, page));
        var validation = tours.validate(input);
        if (!validation.isValid()) {
            throw new IllegalArgumentException("ツアー詳細の検索条件が正しくありません");
        }
        int detailPage = parsePage(departurePage);
        var criteria = validation.criteria();
        var detail = tours.detail(id, criteria.departureFrom(), criteria.departureTo(), detailPage)
            .orElseThrow(() -> new IllegalArgumentException("指定されたツアーが見つかりません"));
        VisitorSession.Current visitor = visitors.resolve(request, response);
        addHeader(model, visitor);
        model.addAttribute("tour", detail);
        model.addAttribute("searchForm", input);
        String csrfToken = visitors.csrfToken(visitor);
        String startReceiptToken = visitor.isLoggedIn()
            ? receptionTokens.issue(visitor.sessionId(), ReservationActions.START) : null;
        model.addAttribute("departureRows", detail.departures().stream()
            .map(departure -> departureRow(departure, criteria.adultCount(), criteria.childCount(),
                tours.today(), tours.bookingDaysBeforeDeparture(), tours.maxPartySize(),
                csrfToken, startReceiptToken)).toList());
        model.addAttribute("today", tours.today());
        model.addAttribute("maxPartySize", tours.maxPartySize());
        model.addAttribute("bookingDaysBeforeDeparture", tours.bookingDaysBeforeDeparture());
        model.addAttribute("departurePage", detail.page());
        model.addAttribute("departurePageCount", detail.pageCount());
        noStore(response);
        return "tour/detail";
    }

    private DepartureRowView departureRow(DepartureInfo departure, int adultCount, int childCount,
                                         java.time.LocalDate today, int bookingDays, int maxPartySize,
                                         String csrfToken, String receiptToken) {
        var rate = taxRates.forDeparture(departure.departureDate());
        return new DepartureRowView(departure.departureId(), TourSearchResultView.format(departure.departureDate()),
            TaxAmounts.inclusiveUnit(departure.adultPrice(), rate), departure.adultPrice(),
            TaxAmounts.inclusiveUnit(departure.childPrice(), rate), departure.childPrice(), departure.remainingSeats(),
            departure.displayStatus(today, bookingDays),
            departure.acceptsReservations(today, bookingDays, adultCount, childCount, 0, maxPartySize),
            csrfToken, receiptToken);
    }

    private static TourSearchInput displayDefaults(TourSearchInput input) {
        return new TourSearchInput(input.destinations(),
            empty(input.departureFrom()), empty(input.departureTo()),
            input.adultCount() == null || input.adultCount().isBlank() ? "1" : input.adultCount(),
            input.childCount() == null || input.childCount().isBlank() ? "0" : input.childCount(),
            empty(input.tourType()), empty(input.maximumAdultPrice()),
            input.sortOrder() == null || input.sortOrder().isBlank() ? "DEPARTURE_DATE" : input.sortOrder(),
            input.page() == null || input.page().isBlank() ? "0" : input.page());
    }

    private static String empty(String value) {
        return value == null ? "" : value;
    }

    private static long parseTourId(String value) {
        var parsed = WholeNumberInput.parse(value);
        if (parsed.isEmpty() || parsed.getAsLong() < 1) {
            throw new IllegalArgumentException("ツアーIDが正しくありません");
        }
        return parsed.getAsLong();
    }

    private static int parsePage(String value) {
        if (value == null || value.isBlank()) {
            return 0;
        }
        var parsed = WholeNumberInput.parse(value);
        if (parsed.isEmpty() || parsed.getAsLong() > Integer.MAX_VALUE / 20) {
            throw new IllegalArgumentException("出発日のページ番号が正しくありません");
        }
        return (int) parsed.getAsLong();
    }

    private void addHeader(Model model, VisitorSession.Current visitor) {
        model.addAttribute("loggedIn", visitor.isLoggedIn());
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("logoutReceiptToken",
            visitor.isLoggedIn() ? receptionTokens.issue(visitor.sessionId(), LOGOUT_ACTION) : null);
    }

    private static Map<String, String> fieldErrors(ErrorSummary errors) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        errors.errors().forEach(error -> fieldErrors.put(error.fieldName(), error.message().text()));
        return fieldErrors;
    }

    private static String label(String field) {
        return switch (field) {
            case "destinations" -> "目的地";
            case "departureFrom" -> "出発日（開始）";
            case "departureTo" -> "出発日（終了）";
            case "adultCount" -> "大人人数";
            case "childCount" -> "子供人数";
            case "tourType" -> "ツアー区分";
            case "maximumAdultPrice" -> "旅行代金の上限";
            case "sortOrder" -> "並び順";
            case "page" -> "ページ";
            default -> field;
        };
    }
}
