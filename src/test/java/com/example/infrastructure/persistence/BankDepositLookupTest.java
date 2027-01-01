package com.example.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-24002")
@DisplayName("REQ-24002 入金明細の識別")
class BankDepositLookupTest extends PostgresTestBase {

    @Test
    @DisplayName("照会番号が同じでも入金日と口座番号を含むキーで明細を区別する")
    void findsTheExactDetail() {
        LocalDate date = LocalDate.of(2027, 3, 1);
        BankDepositEntity first = save(date, "1234567890");
        BankDepositEntity nextDate = save(date.plusDays(1), "1234567890");
        BankDepositEntity otherAccount = save(date, "1234567891");

        assertThat(bankDeposits.findByDepositDateAndAccountNumberAndInquiryNo(date, "1234567890", "INQ-lookup"))
            .get().extracting(BankDepositEntity::getBankDepositId).isEqualTo(first.getBankDepositId());
        assertThat(bankDeposits.findByDepositDateAndAccountNumberAndInquiryNo(date.plusDays(1), "1234567890",
            "INQ-lookup")).get().extracting(BankDepositEntity::getBankDepositId).isEqualTo(nextDate.getBankDepositId());
        assertThat(bankDeposits.findByDepositDateAndAccountNumberAndInquiryNo(date, "1234567891", "INQ-lookup"))
            .get().extracting(BankDepositEntity::getBankDepositId).isEqualTo(otherAccount.getBankDepositId());
        assertThat(bankDeposits.findByDepositDateAndAccountNumberAndInquiryNo(date.plusDays(1), "1234567891",
            "INQ-lookup")).isEmpty();
        assertThat(bankDeposits.findByDepositDateAndAccountNumberAndInquiryNo(date, "1234567890", "not-found"))
            .isEmpty();
    }

    private BankDepositEntity save(LocalDate date, String account) {
        return bankDeposits.saveAndFlush(BankDepositEntity.builder()
            .inquiryNo("INQ-lookup").depositDate(date).accountNumber(account).amount(1000L)
            .remitterName("ヤマダ").matchResult("MATCHED").importJobId("J110").audit(Audit.by(ACTOR)).build());
    }
}
