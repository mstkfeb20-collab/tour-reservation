package com.example.infrastructure.web.reservation;

import com.example.application.reservation.ReservationEntryResult;
import com.example.domain.code.ParticipantType;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.TaxAmounts;
import com.example.domain.reservation.TaxRates;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

@Component
final class ReservationInputScreen {
    private final VisitorSession visitors;
    private final ReservationScreenCommon screenCommon;
    private final TaxRates taxRates;

    ReservationInputScreen(VisitorSession visitors, ReservationScreenCommon screenCommon, TaxRates taxRates) {
        this.visitors = visitors;
        this.screenCommon = screenCommon;
        this.taxRates = taxRates;
    }

    String showInput(Model model, HttpServletResponse response, VisitorSession.Current visitor,
                     ReservationEntryResult.Started started, String receiptToken,
                     Map<String, String> values, Map<String, String> fieldErrors) {
        model.addAttribute("reservation", started);
        addPrices(model, started);
        model.addAttribute("participantSlots", participantSlots(started.party(), started.member().participantType()));
        model.addAttribute("formValues", values);
        model.addAttribute("fieldErrors", fieldErrors);
        List<String> summary = fieldErrors.entrySet().stream()
            .map(error -> errorLabel(error.getKey()) + "：" + error.getValue()).toList();
        model.addAttribute("errorHeadline", "入力内容にエラーが" + summary.size() + "件あります。");
        model.addAttribute("errorSummary", summary);
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("confirmReceiptToken", receiptToken);
        screenCommon.addHeader(model, visitor);
        model.addAttribute("bankTransferErrorMessage",
            screenCommon.bankTransferMessage(started.bankTransferError()));
        screenCommon.noStore(response);
        return "reservation/input";
    }

    void addPrices(Model model, ReservationEntryResult.Started started) {
        var rate = taxRates.forDeparture(started.departureDate());
        model.addAttribute("adultInclusivePrice", TaxAmounts.inclusiveUnit(started.adultPrice(), rate));
        model.addAttribute("childInclusivePrice", TaxAmounts.inclusiveUnit(started.childPrice(), rate));
        model.addAttribute("inclusiveTotal",
            TaxAmounts.booking(started.adultPrice(), started.childPrice(), started.party(), rate).inclusive());
    }

    List<ParticipantSlot> participantSlots(ReservationParty party, ParticipantType firstType) {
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

    private int addSlots(List<ParticipantSlot> slots, int order, ParticipantType type, int count) {
        for (int i = 0; i < count; i++) {
            slots.add(new ParticipantSlot(order++, type, false));
        }
        return order;
    }

    private static String errorLabel(String field) {
        if (field.startsWith("participants[")) {
            return "参加者情報";
        }
        return switch (field) {
            case "contactPhone" -> "電話番号";
            case "contactEmail" -> "メールアドレス";
            case "paymentMethod" -> "支払方法";
            default -> "入力内容";
        };
    }

    public record ParticipantSlot(int order, ParticipantType type, boolean member) {
    }
}
