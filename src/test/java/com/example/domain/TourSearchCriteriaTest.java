package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.code.TourType;
import com.example.domain.tour.TourSearchCriteria;
import com.example.domain.tour.TourSearchInput;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-21005")
@DisplayName("ツアー検索条件")
class TourSearchCriteriaTest {

    private final LocalDate today = LocalDate.of(2026, 12, 12);

    @Test
    @Tag("S-26-005/D-15003/1")
    @DisplayName("条件未指定時は大人1名・出発日の近い順とし全角数字を半角にそろえる")
    void defaultsAndNormalizesNumericInput() {
        var defaults = TourSearchCriteria.validate(TourSearchInput.blank(), today, 9);
        assertThat(defaults.isValid()).isTrue();
        assertThat(defaults.criteria().adultCount()).isOne();
        assertThat(defaults.criteria().childCount()).isZero();
        assertThat(defaults.criteria().sortOrder()).isEqualTo(TourSearchCriteria.SortOrder.DEPARTURE_DATE);

        var zero = TourSearchCriteria.validate(new TourSearchInput(List.of(), "", "", "０", "０", "",
            "０", "", ""), today, 9);
        assertThat(zero.criteria().requiredSeats()).isZero();
        assertThat(zero.criteria().maximumAdultPrice()).isNull();

        var maximumPrice = TourSearchCriteria.validate(new TourSearchInput(List.of(), "", "", "1", "0", "",
            "999999999", "", ""), today, 9);
        assertThat(maximumPrice.criteria().maximumAdultPrice()).isEqualTo(999_999_999);
        assertThat(TourType.OVERNIGHT.label()).isEqualTo("宿泊あり");
    }

    @Test
    @Tag("S-26-005/D-15003/1")
    @DisplayName("過去日・開始終了の逆転・制御文字を含む目的地を該当項目のエラーにする")
    void rejectsPastDatesReversedRangeAndControlCharacters() {
        var pastDate = TourSearchCriteria.validate(new TourSearchInput(List.of(), "2026-12-11", "", "1", "0",
            "",             "", "", ""), today, 9);
        assertThat(pastDate.errors().errors()).extracting("fieldName").contains("departureFrom");

        var reversed = TourSearchCriteria.validate(new TourSearchInput(List.of(), "2026-12-14", "2026-12-13",
            "1", "0", "", "", "", ""), today, 9);
        assertThat(reversed.errors().errors()).extracting("fieldName").contains("departureTo");

        var control = TourSearchCriteria.validate(new TourSearchInput(List.of("東京\n"), "", "", "1", "0",
            "", "", "", ""), today, 9);
        assertThat(control.errors().errors()).extracting("fieldName").contains("destinations");
    }

    @Test
    @Tag("S-26-005/D-15003/1")
    @Tag("S-26-005/D-15003/2")
    @DisplayName("人数は0から9、旅行代金上限は9桁の整数とし小数・符号・不正な並び順を拒否する")
    void validatesNumericBoundariesAndAllowlistedSortOrder() {
        assertThat(valid("9", "9", "999999999").criteria().adultCount()).isEqualTo(9);
        assertInvalid("10", "0", "");
        assertInvalid("1.5", "0", "");
        assertInvalid("-1", "0", "");
        assertInvalid("1e2", "0", "");
        assertInvalid("1", "0", "1000000000");
        var invalidSort = TourSearchCriteria.validate(new TourSearchInput(List.of(), "", "", "1", "0", "",
            "", "adult_price DESC", ""), today, 9);
        assertThat(invalidSort.errors().errors()).extracting("fieldName").contains("sortOrder");
    }

    private TourSearchCriteria.Validation valid(String adults, String children, String price) {
        return TourSearchCriteria.validate(new TourSearchInput(List.of(), "", "", adults, children, "",
            price, "", ""), today, 9);
    }

    private void assertInvalid(String adults, String children, String price) {
        assertThat(valid(adults, children, price).isValid()).isFalse();
    }
}
