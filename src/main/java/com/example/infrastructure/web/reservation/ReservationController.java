package com.example.infrastructure.web.reservation;

import com.example.application.reservation.ReservationEntry;
import com.example.application.reservation.ReservationEntryResult;
import com.example.application.session.ReceptionTokens;
import com.example.domain.code.ParticipantType;
import com.example.domain.reservation.ReservationParty;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class ReservationController {

    private static final String CONFIRM_ACTION = "RESERVATION_CONFIRM";

    private final ReservationEntry entry;
    private final VisitorSession visitors;
    private final ReceptionTokens receptionTokens;

    public ReservationController(ReservationEntry entry, VisitorSession visitors, ReceptionTokens receptionTokens) {
        this.entry = entry;
        this.visitors = visitors;
        this.receptionTokens = receptionTokens;
    }

    @MemberRequired
    @PostMapping("/reservations/new")
    public String start(@RequestParam(name = "departureId", required = false) String departureId,
                        @RequestParam(name = "adultCount", required = false) String adultCount,
                        @RequestParam(name = "childCount", required = false) String childCount,
                        @RequestParam(name = "infantCount", required = false) String infantCount,
                        @RequestParam(name = "_csrf", required = false) String csrfToken,
                        @RequestParam(name = "_receiptToken", required = false) String receiptToken,
                        jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, csrfToken);
        var parsedDepartureId = com.example.domain.input.WholeNumberInput.parse(departureId);
        var party = ReservationParty.parse(adultCount, childCount, infantCount);
        if (parsedDepartureId.isEmpty() || parsedDepartureId.getAsLong() < 1 || party.isEmpty()) {
            model.addAttribute("errorMessage", "入力内容を確認してください。");
            model.addAttribute("errorHeadline", "入力内容にエラーがあります。");
            model.addAttribute("errorSummary", List.of("人数：入力内容を確認してください。"));
            model.addAttribute("loggedIn", true);
            model.addAttribute("csrfToken", visitors.csrfToken(visitor));
            model.addAttribute("logoutReceiptToken",
                receptionTokens.issue(visitor.sessionId(), "LOGOUT"));
            noStore(response);
            return "reservation/unavailable";
        }

        ReservationEntryResult result = entry.start(visitor.sessionId(), visitor.memberId(),
            parsedDepartureId.getAsLong(), party.get(), receiptToken);
        if (result instanceof ReservationEntryResult.Rejected rejected) {
            model.addAttribute("errorMessage", rejectionMessage(rejected.reason()));
            model.addAttribute("errorHeadline", "予約入力を開始できません。");
            model.addAttribute("errorSummary", List.of(rejectionMessage(rejected.reason())));
            model.addAttribute("loggedIn", true);
            model.addAttribute("csrfToken", visitors.csrfToken(visitor));
            model.addAttribute("logoutReceiptToken",
                receptionTokens.issue(visitor.sessionId(), "LOGOUT"));
            noStore(response);
            return "reservation/unavailable";
        }

        var started = (ReservationEntryResult.Started) result;
        model.addAttribute("reservation", started);
        model.addAttribute("participantSlots", participantSlots(started.party(), started.member().participantType()));
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("confirmReceiptToken", receptionTokens.issue(visitor.sessionId(), CONFIRM_ACTION));
        model.addAttribute("loggedIn", true);
        model.addAttribute("logoutReceiptToken", receptionTokens.issue(visitor.sessionId(), "LOGOUT"));
        model.addAttribute("bankTransferErrorMessage", bankTransferMessage(started.bankTransferError()));
        noStore(response);
        return "reservation/input";
    }

    private static List<ParticipantSlot> participantSlots(ReservationParty party, ParticipantType firstType) {
        List<ParticipantSlot> slots = new ArrayList<>();
        slots.add(new ParticipantSlot(1, firstType, true));
        int adults = party.adults() - (firstType == ParticipantType.ADULT ? 1 : 0);
        int children = party.children() - (firstType == ParticipantType.CHILD ? 1 : 0);
        int infants = party.infants() - (firstType == ParticipantType.INFANT ? 1 : 0);
        int order = 2;
        order = addSlots(slots, order, ParticipantType.ADULT, adults);
        order = addSlots(slots, order, ParticipantType.CHILD, children);
        addSlots(slots, order, ParticipantType.INFANT, infants);
        return List.copyOf(slots);
    }

    private static int addSlots(List<ParticipantSlot> slots, int order, ParticipantType type, int count) {
        for (int i = 0; i < count; i++) {
            slots.add(new ParticipantSlot(order++, type, false));
        }
        return order;
    }

    private static String rejectionMessage(ReservationEntryResult.Reason reason) {
        return switch (reason) {
            case DEPARTURE_UNAVAILABLE, SEATS_UNAVAILABLE ->
                "残席が不足しています。出発日を選び直してください。";
            case MEMBER_HOLD_EXISTS ->
                "別の予約を仮押さえ中です。予約入力を続ける前に前の仮押さえを確認してください。";
            case SESSION_EXPIRED ->
                "セッションが切れました。ログインし直してください。";
            case REQUEST_ALREADY_USED ->
                "この操作はすでに受け付けています。画面を更新してください。";
            case MEMBER_UNAVAILABLE ->
                "会員情報を確認できません。ログインし直してください。";
            case INVALID_REQUEST ->
                "入力内容を確認してください。";
        };
    }

    private static String bankTransferMessage(String messageId) {
        if (messageId == null) {
            return null;
        }
        return switch (messageId) {
            case "E-00006" -> "現在、振込先の空きがないため振込を選べません。カードをお選びください。";
            case "E-00011" -> "振込は出発日の21日前までしか選べません。カードをお選びください。";
            case "E-00012" ->
                "この出発日は、銀行の休業日の都合で振込の支払期限を設けられないため、振込を選べません。カードをお選びください。";
            default -> null;
        };
    }

    private static void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    public record ParticipantSlot(int order, ParticipantType type, boolean member) {
    }
}
