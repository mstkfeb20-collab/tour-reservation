package com.example.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.application.job.HeartbeatScheduler;
import com.example.application.job.JobBody;
import com.example.application.job.JobRequest;
import com.example.application.job.JobRunner;
import com.example.application.job.LeasePolicy;
import com.example.application.log.AppLogger;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.job.JobExitCode;
import com.example.domain.job.JobId;
import com.example.domain.job.LeaseStore;
import com.example.domain.job.RunStore;
import com.example.domain.code.MatchResult;
import com.example.domain.outbound.OutboundRequestStore;
import com.example.domain.time.BankCalendar;
import com.example.domain.time.BusinessTime;
import com.example.infrastructure.banktransfer.BankTransferImportJob;
import com.example.infrastructure.banktransfer.If11FileParser;
import com.example.infrastructure.banktransfer.If11Properties;
import com.example.infrastructure.config.BatchConfig;
import com.example.infrastructure.config.FoundationConfig;
import com.example.infrastructure.report.R02CsvWriter;
import com.example.infrastructure.session.JdbcReceptionTokenStore;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Tag("REQ-22009")
@DisplayName("REQ-22009 振込データ取込")
@Import({FoundationConfig.class, BatchConfig.class, JdbcReceptionTokenStore.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BankTransferImportJobDbTest extends PostgresTestBase {

    private static final LocalDate DATE = LocalDate.of(2027, 3, 1);
    private static final Path INPUT = Path.of(System.getProperty("java.io.tmpdir"),
        "if11-test-" + UUID.randomUUID());
    private static final Path REPORT = INPUT.resolve("reports");

    @DynamicPropertySource
    static void inputDirectory(DynamicPropertyRegistry registry) {
        registry.add("app.bank-transfer.if11.input-directory", INPUT::toString);
        registry.add("app.bank-transfer.if11.report-directory", REPORT::toString);
    }

    @Autowired LeaseStore leases;
    @Autowired RunStore runs;
    @Autowired TransactionBoundary tx;
    @Autowired AppLogger log;
    @Autowired HeartbeatScheduler scheduler;
    @Autowired If11Properties properties;
    @Autowired If11FileParser parser;
    @Autowired BankCalendar calendar;
    @Autowired OutboundRequestStore outbound;
    @Autowired @Qualifier("bankTransferImportJob") JobBody body;
    private final List<Long> reservationIds = new ArrayList<>();
    private final List<String> accountNumbers = new ArrayList<>();
    private boolean addedHoliday;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.update("DELETE FROM job_execution WHERE job_id = ?", JobId.J110.name());
        addedHoliday = jdbc.update("INSERT INTO bank_holiday (holiday_date, holiday_name, created_by, updated_by) "
            + "VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING", DATE.withDayOfYear(1), "元日", ACTOR, ACTOR) == 1;
        Files.createDirectories(REPORT);
    }

    @AfterEach
    void cleanUp() throws Exception {
        Files.deleteIfExists(properties.inputFile(DATE));
        if (Files.exists(REPORT)) {
            try (var files = Files.list(REPORT)) {
                for (Path file : files.toList()) {
                    Files.delete(file);
                }
            }
            Files.delete(REPORT);
        }
        Files.deleteIfExists(INPUT);
        jdbc.update("DELETE FROM job_execution WHERE job_id = ?", JobId.J110.name());
        for (String number : accountNumbers) {
            jdbc.update("DELETE FROM bank_deposit WHERE account_number = ?", number);
            jdbc.update("""
                DELETE FROM account_assignment WHERE virtual_account_id IN
                    (SELECT virtual_account_id FROM virtual_account WHERE account_number = ?)
                """, number);
            jdbc.update("DELETE FROM virtual_account WHERE account_number = ?", number);
        }
        for (long id : reservationIds) {
            long departureId = jdbc.queryForObject("SELECT departure_id FROM reservation WHERE reservation_id = ?",
                Long.class, id);
            long tourId = jdbc.queryForObject("SELECT tour_id FROM departure WHERE departure_id = ?",
                Long.class, departureId);
            jdbc.update("DELETE FROM outbound_request WHERE payload ->> 'reservationId' = ?", Long.toString(id));
            jdbc.update("DELETE FROM refund WHERE payment_id IN (SELECT payment_id FROM payment WHERE reservation_id = ?)",
                id);
            jdbc.update("DELETE FROM payment WHERE reservation_id = ?", id);
            jdbc.update("DELETE FROM participant WHERE reservation_id = ?", id);
            jdbc.update("DELETE FROM reservation WHERE reservation_id = ?", id);
            jdbc.update("DELETE FROM departure WHERE departure_id = ?", departureId);
            jdbc.update("DELETE FROM tour WHERE tour_id = ?", tourId);
        }
        if (addedHoliday) {
            jdbc.update("DELETE FROM bank_holiday WHERE holiday_date = ?", DATE.withDayOfYear(1));
        }
    }

    @Override
    long savedReservation(Long memberId) {
        long id = super.savedReservation(memberId);
        reservationIds.add(id);
        jdbc.update("UPDATE reservation SET representative_name = ? WHERE reservation_id = ?", "予約代表者", id);
        return id;
    }

    private String accountNumber() {
        String number = String.format("%07d", next());
        accountNumbers.add(number);
        return number;
    }

    @Test
    @Tag("S-26-009/D-15001/24")
    @DisplayName("J110の不一致を設定された保存先に業務日付付きCSVで保存する")
    void savesMismatchReport() throws Exception {
        String number = accountNumber();
        Files.createDirectories(INPUT);
        Files.write(properties.inputFile(DATE), file(number, 30000));

        assertThat(runner(DATE).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);

        try (var files = Files.list(REPORT)) {
            List<Path> reports = files.toList();
            assertThat(reports).hasSize(1);
            assertThat(reports.getFirst().getFileName().toString())
                .matches("R-02_入金不一致リスト_20270301_\\d{14}\\.csv");
            assertThat(Files.readString(reports.getFirst(), StandardCharsets.UTF_8))
                .isEqualTo("\ufeff入金日,照会番号,入金先口座番号,振込依頼人名,入金額,予約番号,旅行代金,"
                    + "入金累計,不足額,不一致理由\r\n"
                    + "2027-03-01,000001," + number + ",TEST,30000,,,,,割り当てのない口座\r\n"
                    + "合計,割り当てのない口座,1,30000,,,,,,\r\n");
            Path original = reports.getFirst();
            String originalContent = Files.readString(original, StandardCharsets.UTF_8);
            assertThat(runner(DATE).run(JobRequest.rerun(JobId.J110, DATE))).isEqualTo(JobExitCode.NORMAL);
            try (var versions = Files.list(REPORT)) {
                List<Path> sorted = versions.sorted().toList();
                assertThat(sorted).hasSize(2);
                assertThat(sorted.getFirst()).isEqualTo(original);
                assertThat(Files.readString(original, StandardCharsets.UTF_8)).isEqualTo(originalContent);
                assertThat(Files.readString(sorted.getLast(), StandardCharsets.UTF_8)).isEqualTo(originalContent);
            }
        }
    }

    @Test
    @Tag("S-26-009/D-15001/23")
    @DisplayName("同じ日の再実行は取消・訂正を含む新しい版を作り別の日には含めない")
    void savesCorrectionInOnlyTheOriginalBusinessDateVersions() throws Exception {
        String number = accountNumber();
        byte[] normal = file(number, 30000);
        byte[] input = new byte[normal.length + 202];
        int trailer = 2 * 202;
        System.arraycopy(normal, 0, input, 0, trailer);
        System.arraycopy(normal, 202, input, trailer, 202);
        input[trailer + 127] = '1';
        System.arraycopy(normal, trailer, input, trailer + 202, normal.length - trailer);
        put(input, trailer + 202 + 19, "000001");
        put(input, trailer + 202 + 25, "000000030000");
        Files.write(properties.inputFile(DATE), input);

        assertThat(runner(DATE).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
        assertThat(runner(DATE).run(JobRequest.rerun(JobId.J110, DATE))).isEqualTo(JobExitCode.NORMAL);
        List<Path> versions;
        try (var files = Files.list(REPORT)) {
            versions = files.sorted().toList();
        }
        assertThat(versions).hasSize(2);
        assertThat(versions.getFirst().getFileName().toString())
            .matches("R-02_入金不一致リスト_20270301_\\d{14}\\.csv");
        assertThat(versions.getLast().getFileName().toString())
            .matches("R-02_入金不一致リスト_20270301_\\d{14}\\.csv");
        String first = Files.readString(versions.getFirst(), StandardCharsets.UTF_8);
        String latest = Files.readString(versions.getLast(), StandardCharsets.UTF_8);
        assertThat(latest).isEqualTo(first);
        assertThat(Arrays.stream(latest.split("\r\n"))
            .filter(line -> line.endsWith(",取消・訂正の明細"))).hasSize(1);
        assertThat(Arrays.stream(latest.split("\r\n"))
            .filter(line -> line.endsWith(",割り当てのない口座"))).hasSize(1);

        LocalDate nextDate = DATE.plusDays(1);
        Path nextInput = properties.inputFile(nextDate);
        try {
            Files.write(nextInput, normal);
            assertThat(runner(nextDate).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
            try (var files = Files.list(REPORT)) {
                Path nextReport = files.filter(path -> path.getFileName().toString().contains("_20270302_"))
                    .findFirst().orElseThrow();
                assertThat(Files.readString(nextReport, StandardCharsets.UTF_8)).doesNotContain("取消・訂正の明細");
            }
        } finally {
            Files.deleteIfExists(nextInput);
        }
    }

    @Test
    @Tag("S-26-009/D-15001/31")
    @DisplayName("ファイルの入金を予約に結び付け、入金済とメール送信要求を記録する")
    void importsPaymentAndRecordsMail() throws Exception {
        long reservationId = savedReservation(null);
        participants.saveAndFlush(participant(reservationId, 1).build());
        PaymentEntity payment = payments.saveAndFlush(bankTransferPayment(reservationId).build());
        String number = accountNumber();
        VirtualAccountEntity account = virtualAccounts.saveAndFlush(VirtualAccountEntity.builder()
            .accountNumber(number).status("ASSIGNED").reservationId(reservationId).audit(Audit.by(ACTOR)).build());
        accountAssignments.saveAndFlush(AccountAssignmentEntity.builder()
            .virtualAccountId(account.getVirtualAccountId()).reservationId(reservationId)
            .assignedAt(DATE.minusDays(1).atStartOfDay(BusinessTime.JST).toInstant()).audit(Audit.by(ACTOR)).build());
        Files.createDirectories(INPUT);
        Files.write(properties.inputFile(DATE), file(number));

        JobRunner runner = runner(DATE);
        assertThat(runner.run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
        assertThat(jdbc.queryForObject("SELECT status FROM payment WHERE payment_id = ?", String.class,
            payment.getPaymentId())).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT paid_amount FROM payment WHERE payment_id = ?", Integer.class,
            payment.getPaymentId())).isEqualTo(80000);
        assertThat(jdbc.queryForObject("SELECT reservation_id FROM bank_deposit WHERE account_number = ?",
            Long.class, number)).isEqualTo(reservationId);
        assertThat(jdbc.queryForObject("""
            SELECT payload ->> 'template' FROM outbound_request WHERE request_key = ?
            """, String.class, "payment-confirmed:" + payment.getPaymentId())).isEqualTo("M-00005");
        assertThat(jdbc.queryForObject("""
            SELECT payload ->> 'to' FROM outbound_request WHERE request_key = ?
            """, String.class, "payment-confirmed:" + payment.getPaymentId())).isEqualTo("contact@example.com");
        assertThat(jdbc.queryForObject("""
            SELECT payload ->> 'representativeName' FROM outbound_request WHERE request_key = ?
            """, String.class, "payment-confirmed:" + payment.getPaymentId())).isEqualTo("予約代表者");
        assertMailAmounts(payment.getPaymentId(), 80000, 80000, 0);
        assertThat(runner.run(JobRequest.rerun(JobId.J110, DATE))).isEqualTo(JobExitCode.NORMAL);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_deposit WHERE account_number = ?",
            Integer.class, number)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT paid_amount FROM payment WHERE payment_id = ?", Integer.class,
            payment.getPaymentId())).isEqualTo(80000);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbound_request WHERE request_key = ?",
            Integer.class, "payment-confirmed:" + payment.getPaymentId())).isEqualTo(1);
    }

    @Test
    @Tag("S-26-009/D-15001/31")
    @Tag("S-26-009/D-15001/32")
    @DisplayName("一部入金では送らず累計が旅行代金に達したときに送信要求を1件記録する")
    void recordsMailOnlyWhenPartialPaymentsReachTotal() throws Exception {
        long reservationId = savedReservation(null);
        PaymentEntity payment = payments.saveAndFlush(bankTransferPayment(reservationId).build());
        String number = assignedAccount(reservationId);
        Files.createDirectories(INPUT);
        Files.write(properties.inputFile(DATE), file(number, 30000));
        JobRunner runner = runner(DATE);

        assertThat(runner.run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
        assertThat(mailCount(payment.getPaymentId())).isZero();
        byte[] second = file(number, 50000);
        put(second, 202 + 1, "000002");
        Files.write(properties.inputFile(DATE), second);
        assertThat(runner.run(JobRequest.rerun(JobId.J110, DATE))).isEqualTo(JobExitCode.NORMAL);
        assertThat(mailCount(payment.getPaymentId())).isEqualTo(1);
        assertMailAmounts(payment.getPaymentId(), 80000, 80000, 0);
    }

    @Test
    @Tag("S-26-009/D-15001/31")
    @DisplayName("取消済・入金済の予約と割り当てのない口座への入金では送信要求を作らない")
    void doesNotSendForCancelledPaidOrUnassignedDeposits() throws Exception {
        long cancelled = savedReservation(null);
        jdbc.update("""
            UPDATE reservation SET status = 'RESERVATION_CANCELLED', cancel_reason = 'CUSTOMER_CANCEL',
                cancelled_at = clock_timestamp() WHERE reservation_id = ?
            """, cancelled);
        PaymentEntity cancelledPayment = payments.saveAndFlush(bankTransferPayment(cancelled).build());
        long paid = savedReservation(null);
        PaymentEntity paidPayment = payments.saveAndFlush(bankTransferPayment(paid)
            .status("PAID").paidAmount(80000).build());
        String cancelledAccount = assignedAccount(cancelled);
        String paidAccount = assignedAccount(paid);
        String unassignedAccount = accountNumber();
        int before = jdbc.queryForObject("SELECT count(*) FROM outbound_request WHERE request_key LIKE "
            + "'payment-confirmed:%'", Integer.class);
        Files.createDirectories(INPUT);
        JobRunner runner = runner(DATE);
        String[] accounts = {cancelledAccount, paidAccount, unassignedAccount};
        for (int i = 0; i < accounts.length; i++) {
            Files.write(properties.inputFile(DATE), file(accounts[i], 1000));
            JobRequest request = i == 0 ? JobRequest.scheduled(JobId.J110) : JobRequest.rerun(JobId.J110, DATE);
            assertThat(runner.run(request)).isEqualTo(JobExitCode.NORMAL);
        }
        assertThat(mailCount(cancelledPayment.getPaymentId())).isZero();
        assertThat(mailCount(paidPayment.getPaymentId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbound_request WHERE request_key LIKE "
            + "'payment-confirmed:%'", Integer.class)).isEqualTo(before);
        assertThat(jdbc.queryForList("SELECT match_result FROM bank_deposit WHERE account_number IN (?, ?, ?) "
            + "ORDER BY bank_deposit_id", String.class, cancelledAccount, paidAccount, unassignedAccount))
            .containsExactly("MATCH_CANCELLED_DEPOSIT", "MATCH_PAID_ACCOUNT_DEPOSIT", "UNASSIGNED_ACCOUNT");
    }

    @Test
    @Tag("S-26-009/D-15001/4")
    @DisplayName("営業日のファイル未着は異常、休業日はファイルなしで正常に終わる")
    void missingBusinessDayFileAndHoliday() {
        assertThat(runner(DATE).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
        LocalDate sunday = DATE.minusDays(1);
        assertThat(runner(sunday).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
    }

    @Test
    @DisplayName("共有の保存先がないときはフォルダを作らず異常終了する")
    void missingReportDirectoryFailsWithoutCreatingIt() throws Exception {
        Files.write(properties.inputFile(DATE), file(accountNumber()));
        Files.delete(REPORT);

        assertThat(runner(DATE).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(REPORT).doesNotExist();
    }

    @Test
    @DisplayName("共有の受け取り場所がないときはフォルダを作らず異常終了する")
    void missingInputDirectoryFailsWithoutCreatingIt() throws Exception {
        Files.delete(REPORT);
        Files.delete(INPUT);

        assertThat(runner(DATE).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(INPUT).doesNotExist();
    }

    @Test
    @Tag("S-26-009/D-15001/29")
    @DisplayName("トレーラが不一致のファイルは入金を1件も記録せず異常終了する")
    void rejectsTrailerMismatchBeforeImport() throws Exception {
        String number = accountNumber();
        byte[] invalid = file(number);
        invalid[2 * 202 + 6] = '2';
        Files.createDirectories(INPUT);
        Files.write(properties.inputFile(DATE), invalid);

        assertThat(runner(DATE).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_deposit WHERE account_number = ?",
            Integer.class, number)).isZero();
    }

    @Test
    @Tag("S-26-009/D-15001/17")
    @DisplayName("業務日付の暦がなければ異常終了する")
    void missingCalendarFails() {
        LocalDate missing = LocalDate.of(2141, 3, 1);
        assertThat(runner(missing).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
    }

    @Test
    @Tag("S-26-009/D-15008/6")
    @DisplayName("メール要求を作れない明細は入金と支払を取り消し、修復後の再実行で取り込む")
    void rollsBackDetailAndRetries() throws Exception {
        long reservationId = savedReservation(null);
        jdbc.update("UPDATE reservation SET representative_name = NULL WHERE reservation_id = ?", reservationId);
        PaymentEntity payment = payments.saveAndFlush(bankTransferPayment(reservationId).build());
        String number = accountNumber();
        VirtualAccountEntity account = virtualAccounts.saveAndFlush(VirtualAccountEntity.builder()
            .accountNumber(number).status("ASSIGNED").reservationId(reservationId).audit(Audit.by(ACTOR)).build());
        accountAssignments.saveAndFlush(AccountAssignmentEntity.builder()
            .virtualAccountId(account.getVirtualAccountId()).reservationId(reservationId)
            .assignedAt(DATE.minusDays(1).atStartOfDay(BusinessTime.JST).toInstant()).audit(Audit.by(ACTOR)).build());
        Files.createDirectories(INPUT);
        Files.write(properties.inputFile(DATE), file(number, 30000, 50000));
        JobRunner runner = runner(DATE);

        assertThat(runner.run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_deposit WHERE account_number = ?",
            Integer.class, number)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT paid_amount FROM payment WHERE payment_id = ?",
            Integer.class, payment.getPaymentId())).isEqualTo(30000);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbound_request WHERE request_key = ?",
            Integer.class, "payment-confirmed:" + payment.getPaymentId())).isZero();

        jdbc.update("UPDATE reservation SET representative_name = ? WHERE reservation_id = ?", "予約代表者",
            reservationId);
        assertThat(runner.run(JobRequest.rerun(JobId.J110, DATE))).isEqualTo(JobExitCode.NORMAL);
        assertThat(jdbc.queryForObject("SELECT paid_amount FROM payment WHERE payment_id = ?",
            Integer.class, payment.getPaymentId())).isEqualTo(80000);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_deposit WHERE account_number = ?",
            Integer.class, number)).isEqualTo(2);
        assertThat(mailCount(payment.getPaymentId())).isEqualTo(1);
    }

    @Test
    @Tag("S-26-009/D-15008/6")
    @DisplayName("送信要求の登録後に失敗した明細は入金・支払・要求を戻して再実行できる")
    void rollsBackWhenMailRegistrationFails() throws Exception {
        long reservationId = savedReservation(null);
        PaymentEntity payment = payments.saveAndFlush(bankTransferPayment(reservationId).build());
        String number = assignedAccount(reservationId);
        Files.createDirectories(INPUT);
        Files.write(properties.inputFile(DATE), file(number));
        OutboundRequestStore failing = org.mockito.Mockito.mock(OutboundRequestStore.class);
        org.mockito.Mockito.when(failing.register(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
            .thenAnswer(invocation -> {
                outbound.register(invocation.getArgument(0), invocation.getArgument(1));
                throw new IllegalStateException("test failure after registration");
            });
        JobBody failingBody = new BankTransferImportJob(properties, parser, calendar, jdbc, failing, rows -> { });

        assertThat(runner(DATE, failingBody).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.ABNORMAL);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_deposit WHERE account_number = ?",
            Integer.class, number)).isZero();
        assertThat(jdbc.queryForObject("SELECT paid_amount FROM payment WHERE payment_id = ?",
            Integer.class, payment.getPaymentId())).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM payment WHERE payment_id = ?",
            String.class, payment.getPaymentId())).isEqualTo("UNPAID");
        assertThat(mailCount(payment.getPaymentId())).isZero();
        assertThat(runner(DATE).run(JobRequest.rerun(JobId.J110, DATE))).isEqualTo(JobExitCode.NORMAL);
        assertThat(mailCount(payment.getPaymentId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_deposit WHERE account_number = ?",
            Integer.class, number)).isEqualTo(1);
        assertMailAmounts(payment.getPaymentId(), 80000, 80000, 0);
    }

    @Test
    @Tag("S-26-009/D-15001/12")
    @DisplayName("同じ照会番号でも勘定日か口座が異なる入金を別々に記録する")
    void distinguishesDetailsByDateAndAccount() throws Exception {
        long reservationId = savedReservation(null);
        participants.saveAndFlush(participant(reservationId, 1).build());
        PaymentEntity payment = payments.saveAndFlush(bankTransferPayment(reservationId).build());
        String number = accountNumber();
        VirtualAccountEntity account = virtualAccounts.saveAndFlush(VirtualAccountEntity.builder()
            .accountNumber(number).status("ASSIGNED").reservationId(reservationId).audit(Audit.by(ACTOR)).build());
        accountAssignments.saveAndFlush(AccountAssignmentEntity.builder()
            .virtualAccountId(account.getVirtualAccountId()).reservationId(reservationId)
            .assignedAt(DATE.minusDays(1).atStartOfDay(BusinessTime.JST).toInstant()).audit(Audit.by(ACTOR)).build());
        byte[] firstGroup = file(number, 40000, 40000);
        put(firstGroup, 2 * 202 + 1, "000001");
        put(firstGroup, 2 * 202 + 7, "270302");
        String otherNumber = accountNumber();
        byte[] secondGroup = file(otherNumber, 1000);
        byte[] file = Arrays.copyOf(firstGroup, firstGroup.length - 200 + secondGroup.length);
        System.arraycopy(secondGroup, 0, file, firstGroup.length - 200, secondGroup.length);
        Files.createDirectories(INPUT);
        Files.write(properties.inputFile(DATE), file);
        JobRunner runner = runner(DATE);

        assertThat(runner.run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
        assertThat(runner.run(JobRequest.rerun(JobId.J110, DATE))).isEqualTo(JobExitCode.NORMAL);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_deposit WHERE account_number = ?",
            Integer.class, number)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_deposit WHERE account_number = ?",
            Integer.class, otherNumber)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT paid_amount FROM payment WHERE payment_id = ?",
            Integer.class, payment.getPaymentId())).isEqualTo(80000);
    }

    @Test
    @Tag("S-26-009/D-15001/8")
    @Tag("S-26-009/D-15001/31")
    @Tag("S-26-009/D-15001/32")
    @DisplayName("分割入金の累計が代金を超えたとき超過分だけ返金対象になる")
    void partialThenOverpayment() throws Exception {
        long reservationId = savedReservation(null);
        participants.saveAndFlush(participant(reservationId, 1).build());
        PaymentEntity payment = payments.saveAndFlush(bankTransferPayment(reservationId).build());
        String number = accountNumber();
        VirtualAccountEntity account = virtualAccounts.saveAndFlush(VirtualAccountEntity.builder()
            .accountNumber(number).status("ASSIGNED").reservationId(reservationId).audit(Audit.by(ACTOR)).build());
        accountAssignments.saveAndFlush(AccountAssignmentEntity.builder()
            .virtualAccountId(account.getVirtualAccountId()).reservationId(reservationId)
            .assignedAt(DATE.minusDays(1).atStartOfDay(BusinessTime.JST).toInstant()).audit(Audit.by(ACTOR)).build());
        Files.createDirectories(INPUT);
        Files.write(properties.inputFile(DATE), file(number, 79999, 2));
        JobRunner runner = runner(DATE);

        assertThat(runner.run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
        assertThat(jdbc.queryForList("SELECT match_result FROM bank_deposit WHERE account_number = ? "
            + "ORDER BY bank_deposit_id", String.class, number)).containsExactly("UNDERPAID", "OVERPAID");
        assertThat(jdbc.queryForObject("SELECT paid_amount FROM payment WHERE payment_id = ?",
            Integer.class, payment.getPaymentId())).isEqualTo(80001);
        assertThat(jdbc.queryForObject("SELECT status FROM payment WHERE payment_id = ?",
            String.class, payment.getPaymentId())).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT amount FROM refund WHERE payment_id = ?",
            Integer.class, payment.getPaymentId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT reason FROM refund WHERE payment_id = ?",
            String.class, payment.getPaymentId())).isEqualTo("OVERPAYMENT");
        assertThat(mailCount(payment.getPaymentId())).isEqualTo(1);
        assertMailAmounts(payment.getPaymentId(), 80001, 80000, 1);
        assertThat(runner.run(JobRequest.rerun(JobId.J110, DATE))).isEqualTo(JobExitCode.NORMAL);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refund WHERE payment_id = ?",
            Integer.class, payment.getPaymentId())).isEqualTo(1);
        assertThat(mailCount(payment.getPaymentId())).isEqualTo(1);
    }

    @Test
    @Tag("S-26-009/D-15003/2")
    @DisplayName("再割当日の前日・同日・翌日を前の予約・不一致・次の予約に振り分ける")
    void assignsByAccountingDate() throws Exception {
        long previous = savedReservation(null);
        long next = savedReservation(null);
        PaymentEntity firstPayment = payments.saveAndFlush(bankTransferPayment(previous).build());
        PaymentEntity secondPayment = payments.saveAndFlush(bankTransferPayment(next).build());
        String number = accountNumber();
        VirtualAccountEntity account = virtualAccounts.saveAndFlush(VirtualAccountEntity.builder()
            .accountNumber(number).status("ASSIGNED").reservationId(next).audit(Audit.by(ACTOR)).build());
        accountAssignments.saveAndFlush(AccountAssignmentEntity.builder()
            .virtualAccountId(account.getVirtualAccountId()).reservationId(previous)
            .assignedAt(DATE.minusMonths(1).atStartOfDay(BusinessTime.JST).toInstant())
            .releasedOn(DATE.minusDays(1)).audit(Audit.by(ACTOR)).build());
        accountAssignments.saveAndFlush(AccountAssignmentEntity.builder()
            .virtualAccountId(account.getVirtualAccountId()).reservationId(next)
            .assignedAt(DATE.atStartOfDay(BusinessTime.JST).toInstant()).audit(Audit.by(ACTOR)).build());
        byte[] file = file(number, 30000, 30000, 30000);
        put(file, 202 + 7, "270228");
        put(file, 3 * 202 + 7, "270302");
        Files.createDirectories(INPUT);
        Files.write(properties.inputFile(DATE), file);

        assertThat(runner(DATE).run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
        assertThat(jdbc.queryForList("SELECT match_result FROM bank_deposit WHERE account_number = ? "
            + "ORDER BY inquiry_no", String.class, number))
            .containsExactly("UNDERPAID", "REASSIGNMENT_DAY_DEPOSIT", "UNDERPAID");
        assertThat(jdbc.queryForList("SELECT reservation_id FROM bank_deposit WHERE account_number = ? "
            + "ORDER BY inquiry_no", Long.class, number)).containsExactly(previous, null, next);
        assertThat(jdbc.queryForObject("SELECT paid_amount FROM payment WHERE payment_id = ?",
            Integer.class, firstPayment.getPaymentId())).isEqualTo(30000);
        assertThat(jdbc.queryForObject("SELECT paid_amount FROM payment WHERE payment_id = ?",
            Integer.class, secondPayment.getPaymentId())).isEqualTo(30000);
    }

    @Test
    @Tag("S-26-009/D-15001/19")
    @Tag("S-26-009/D-15001/20")
    @Tag("S-26-009/D-15001/22")
    @DisplayName("同じキーの取消明細を取り込まず、部分入金とともにR-02行を再実行でも作る")
    void buildsMismatchRowsIncludingCancellationOnRerun() throws Exception {
        assertThat(MatchResult.BANK_CORRECTION.code()).isEqualTo("BANK_CORRECTION");
        assertThat(MatchResult.BANK_CORRECTION.isMismatch()).isTrue();
        assertThat(MatchResult.BANK_CORRECTION.persisted()).isFalse();
        long reservationId = savedReservation(null);
        PaymentEntity payment = payments.saveAndFlush(bankTransferPayment(reservationId).build());
        String number = accountNumber();
        VirtualAccountEntity account = virtualAccounts.saveAndFlush(VirtualAccountEntity.builder()
            .accountNumber(number).status("ASSIGNED").reservationId(reservationId).audit(Audit.by(ACTOR)).build());
        accountAssignments.saveAndFlush(AccountAssignmentEntity.builder()
            .virtualAccountId(account.getVirtualAccountId()).reservationId(reservationId)
            .assignedAt(DATE.minusDays(1).atStartOfDay(BusinessTime.JST).toInstant()).audit(Audit.by(ACTOR)).build());
        byte[] normal = file(number, 30000);
        byte[] input = new byte[normal.length + 202];
        int trailer = 2 * 202;
        System.arraycopy(normal, 0, input, 0, trailer);
        System.arraycopy(normal, 202, input, trailer, 202);
        input[trailer + 127] = '1';
        System.arraycopy(normal, trailer, input, trailer + 202, normal.length - trailer);
        put(input, trailer + 202 + 19, "000001");
        put(input, trailer + 202 + 25, "000000030000");
        Files.createDirectories(INPUT);
        Files.write(properties.inputFile(DATE), input);
        List<List<R02CsvWriter.Row>> reports = new ArrayList<>();
        List<String> logs = new ArrayList<>();
        JobBody reportingBody = new BankTransferImportJob(properties, parser, calendar, jdbc, outbound, reports::add);
        JobRunner runner = runner(DATE, reportingBody,
            new AppLogger((level, line) -> logs.add(line), Clock.systemUTC()));

        assertThat(runner.run(JobRequest.scheduled(JobId.J110))).isEqualTo(JobExitCode.NORMAL);
        jdbc.update("UPDATE account_assignment SET released_on = ? WHERE virtual_account_id = ?",
            DATE.plusDays(1), account.getVirtualAccountId());
        jdbc.update("UPDATE virtual_account SET status = ?, reservation_id = NULL WHERE virtual_account_id = ?",
            "AVAILABLE", account.getVirtualAccountId());
        assertThat(runner.run(JobRequest.rerun(JobId.J110, DATE))).isEqualTo(JobExitCode.NORMAL);
        assertThat(reports).hasSize(2);
        assertThat(reports.get(1)).isEqualTo(reports.get(0));
        assertThat(reports.get(0)).hasSize(2);
        R02CsvWriter.Row partial = reports.get(0).get(0);
        R02CsvWriter.Row correction = reports.get(0).get(1);
        assertThat(partial.reason()).isEqualTo("金額不足");
        assertThat(partial.paidAmount()).isEqualTo(30000);
        assertThat(partial.shortage()).isEqualTo(50000);
        assertThat(correction.reason()).isEqualTo("取消・訂正の明細");
        assertThat(correction.reservationNo()).isEqualTo(partial.reservationNo());
        assertThat(correction.savedTotalPrice()).isEqualTo(80000);
        assertThat(correction.paidAmount()).isNull();
        assertThat(correction.shortage()).isNull();
        assertThat(new String(new R02CsvWriter().write(reports.get(0)), StandardCharsets.UTF_8))
            .contains("合計,取消・訂正の明細,1,30000");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_deposit WHERE account_number = ?",
            Integer.class, number)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT paid_amount FROM payment WHERE payment_id = ?",
            Integer.class, payment.getPaymentId())).isEqualTo(30000);
        assertThat(jdbc.queryForObject("SELECT status FROM payment WHERE payment_id = ?",
            String.class, payment.getPaymentId())).isEqualTo("UNPAID");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refund WHERE payment_id = ?",
            Integer.class, payment.getPaymentId())).isZero();
        assertThat(logs).noneMatch(line -> line.contains("JOB_ABNORMAL"));
    }

    private JobRunner runner(LocalDate date) {
        return runner(date, body);
    }

    private String assignedAccount(long reservationId) {
        String number = accountNumber();
        VirtualAccountEntity account = virtualAccounts.saveAndFlush(VirtualAccountEntity.builder()
            .accountNumber(number).status("ASSIGNED").reservationId(reservationId).audit(Audit.by(ACTOR)).build());
        accountAssignments.saveAndFlush(AccountAssignmentEntity.builder()
            .virtualAccountId(account.getVirtualAccountId()).reservationId(reservationId)
            .assignedAt(DATE.minusDays(1).atStartOfDay(BusinessTime.JST).toInstant()).audit(Audit.by(ACTOR)).build());
        return number;
    }

    private int mailCount(long paymentId) {
        return jdbc.queryForObject("SELECT count(*) FROM outbound_request WHERE request_key = ?",
            Integer.class, "payment-confirmed:" + paymentId);
    }

    private void assertMailAmounts(long paymentId, int amount, int totalPrice, int excessAmount) {
        assertThat(jdbc.queryForList("""
            SELECT payload ->> 'amount' AS amount, payload ->> 'totalPrice' AS total_price,
                payload ->> 'excessAmount' AS excess_amount
            FROM outbound_request WHERE request_key = ?
            """, "payment-confirmed:" + paymentId)).singleElement().satisfies(values ->
                assertThat(values.values()).containsExactly(
                    Integer.toString(amount), Integer.toString(totalPrice), Integer.toString(excessAmount)));
    }

    private JobRunner runner(LocalDate date, JobBody jobBody) {
        return runner(date, jobBody, log);
    }

    private JobRunner runner(LocalDate date, JobBody jobBody, AppLogger logger) {
        Clock clock = Clock.fixed(date.atTime(3, 0).atZone(BusinessTime.JST).toInstant(), BusinessTime.JST);
        return new JobRunner(leases, runs, tx, clock, logger, LeasePolicy.STANDARD, scheduler,
            error -> false, () -> UUID.randomUUID().toString(), () -> UUID.randomUUID().toString(), List.of(jobBody));
    }

    private static byte[] file(String accountNumber, long... suppliedAmounts) {
        long[] amounts = suppliedAmounts.length == 0 ? new long[] {80000} : suppliedAmounts;
        byte[][] records = new byte[amounts.length + 3][200];
        for (byte[] record : records) {
            Arrays.fill(record, (byte) ' ');
        }
        put(records[0], 0, "101");
        put(records[0], 60, accountNumber);
        long total = 0;
        for (int i = 0; i < amounts.length; i++) {
            put(records[i + 1], 0, String.format("2%06d270301", i + 1));
            put(records[i + 1], 19, String.format("%010d", amounts[i]));
            put(records[i + 1], 49, "TEST");
            total += amounts[i];
        }
        put(records[amounts.length + 1], 0,
            String.format("8%06d%012d000000000000000000", amounts.length, total));
        put(records[amounts.length + 2], 0, "9");
        byte[] file = new byte[records.length * 202 - 2];
        for (int i = 0; i < records.length; i++) {
            System.arraycopy(records[i], 0, file, i * 202, 200);
            if (i < records.length - 1) {
                file[i * 202 + 200] = '\r';
                file[i * 202 + 201] = '\n';
            }
        }
        return file;
    }

    private static void put(byte[] record, int position, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(bytes, 0, record, position, bytes.length);
    }
}
