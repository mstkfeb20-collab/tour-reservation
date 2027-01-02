package com.example.infrastructure.web.reservation;

import com.example.application.reservation.ReservationActions;
import com.example.application.reservation.ReservationEntryResult;
import com.example.application.reservation.StartReservationHold;
import com.example.application.session.ReceptionTokens;
import com.example.domain.code.SessionEndReason;
import com.example.domain.message.MessageId;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.ReservationParameters;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.ui.Model;

@Controller
public final class ReservationInputController {
    private static final String CONFIRM_ACTION = "RESERVATION_CONFIRM";
    private final StartReservationHold startReservationHold;
    private final VisitorSession visitors;
    private final ReceptionTokens receptionTokens;
    private final ReservationInputScreen inputScreen;
    private final ReservationScreenCommon screenCommon;
    private final ReservationParameters parameters;

    public ReservationInputController(StartReservationHold startReservationHold, VisitorSession visitors,
                                      ReceptionTokens receptionTokens, ReservationInputScreen inputScreen,
                                      ReservationScreenCommon screenCommon, ReservationParameters parameters) {
        this.startReservationHold = startReservationHold;
        this.visitors = visitors;
        this.receptionTokens = receptionTokens;
        this.inputScreen = inputScreen;
        this.screenCommon = screenCommon;
        this.parameters = parameters;
    }

    @MemberRequired
    @PostMapping("/reservations/new")
    public String start(@RequestParam(name = "departureId", required = false) String departureId,
                        @RequestParam(name = "adultCount", required = false) String adultCount,
                        @RequestParam(name = "childCount", required = false) String childCount,
                        @RequestParam(name = "infantCount", required = false) String infantCount,
                        @RequestParam(name = "replaceExisting", defaultValue = "false") boolean replaceExisting,
                        @RequestParam(name = "_csrf", required = false) String csrfToken,
                        @RequestParam(name = "_receiptToken", required = false) String receiptToken,
                        jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        var visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, csrfToken);
        var parsedDepartureId = com.example.domain.input.WholeNumberInput.parse(departureId);
        var party = ReservationParty.parse(adultCount, childCount, infantCount, parameters.maxPartySize());
        if (parsedDepartureId.isEmpty() || parsedDepartureId.getAsLong() < 1 || party.isEmpty()) {
            model.addAttribute("errorMessage", MessageId.E_00001.text());
            model.addAttribute("errorHeadline", "入力内容にエラーがあります。");
            model.addAttribute("errorSummary", List.of("人数：" + MessageId.E_00001.text()));
            model.addAttribute("loggedIn", true);
            model.addAttribute("csrfToken", visitors.csrfToken(visitor));
            model.addAttribute("logoutReceiptToken",
                receptionTokens.issue(visitor.sessionId(), SessionEndReason.LOGOUT.code()));
            screenCommon.noStore(response);
            return "reservation/unavailable";
        }
        ReservationEntryResult result = startReservationHold.start(visitor.sessionId(), visitor.memberId(),
            parsedDepartureId.getAsLong(), party.get(), receiptToken, replaceExisting);
        if (result instanceof ReservationEntryResult.ExistingHold existingHold) {
            model.addAttribute("existingHold", existingHold);
            model.addAttribute("startReceiptToken", receiptToken);
            model.addAttribute("csrfToken", visitors.csrfToken(visitor));
            model.addAttribute("loggedIn", true);
            model.addAttribute("logoutReceiptToken",
                receptionTokens.issue(visitor.sessionId(), SessionEndReason.LOGOUT.code()));
            screenCommon.noStore(response);
            return "reservation/hold-conflict";
        }
        if (result instanceof ReservationEntryResult.Rejected rejected) {
            model.addAttribute("errorMessage", screenCommon.rejectionMessage(rejected.reason()));
            model.addAttribute("errorHeadline", "予約入力を開始できません。");
            model.addAttribute("errorSummary", List.of(screenCommon.rejectionMessage(rejected.reason())));
            model.addAttribute("loggedIn", true);
            model.addAttribute("csrfToken", visitors.csrfToken(visitor));
            model.addAttribute("logoutReceiptToken",
                receptionTokens.issue(visitor.sessionId(), SessionEndReason.LOGOUT.code()));
            screenCommon.noStore(response);
            return "reservation/unavailable";
        }
        var started = (ReservationEntryResult.Started) result;
        model.addAttribute("reservation", started);
        inputScreen.addPrices(model, started);
        model.addAttribute("participantSlots", inputScreen.participantSlots(started.party(), started.member().participantType()));
        model.addAttribute("formValues", Map.of());
        model.addAttribute("fieldErrors", Map.of());
        model.addAttribute("errorHeadline", null);
        model.addAttribute("errorSummary", List.of());
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("confirmReceiptToken", receptionTokens.issue(visitor.sessionId(), CONFIRM_ACTION));
        model.addAttribute("loggedIn", true);
        model.addAttribute("logoutReceiptToken",
            receptionTokens.issue(visitor.sessionId(), SessionEndReason.LOGOUT.code()));
        model.addAttribute("bankTransferErrorMessage", screenCommon.bankTransferMessage(started.bankTransferError()));
        screenCommon.noStore(response);
        return "reservation/input";
    }
}
