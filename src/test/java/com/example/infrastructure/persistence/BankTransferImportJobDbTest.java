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
import com.example.domain.time.BusinessTime;
import com.example.infrastructure.banktransfer.If11Properties;
import com.example.infrastructure.config.BatchConfig;
import com.example.infrastructure.config.FoundationConfig;
import com.example.infrastructure.session.JdbcReceptionTokenStore;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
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

    @DynamicPropertySource
    static void inputDirectory(DynamicPropertyRegistry registry) {
        registry.add("app.bank-transfer.if11.input-directory", INPUT::toString);
    }

    @Autowired LeaseStore leases;
    @Autowired RunStore runs;
    @Autowired TransactionBoundary tx;
    @Autowired AppLogger log;
    @Autowired HeartbeatScheduler scheduler;
    @Autowired If11Properties properties;
    @Autowired @Qualifier("bankTransferImportJob") JobBody body;

    @AfterEach
    void cleanUp() throws Exception {
        Files.deleteIfExists(properties.inputFile(DATE));
        Files.deleteIfExists(INPUT);
        jdbc.update("DELETE FROM job_execution WHERE job_id = ?", JobId.J110.name());
    }

    @Test
    @DisplayName("ファイルの入金を予約に結び付け、入金済とメール送信要求を記録する")
    void importsPaymentAndRecordsMail() throws Exception {
        jdbc.update("DELETE FROM job_execution WHERE job_id = ?", JobId.J110.name());
        jdbc.update("INSERT INTO bank_holiday (holiday_date, holiday_name, created_by, updated_by) "
            + "VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING", DATE.withDayOfYear(1), "元日", ACTOR, ACTOR);
        long reservationId = savedReservation(null);
        participants.saveAndFlush(participant(reservationId, 1).build());
        PaymentEntity payment = payments.saveAndFlush(bankTransferPayment(reservationId).build());
        String number = String.format("%07d", next());
        VirtualAccountEntity account = virtualAccounts.saveAndFlush(VirtualAccountEntity.builder()
            .accountNumber(number).status("ASSIGNED").reservationId(reservationId).audit(Audit.by(ACTOR)).build());
        accountAssignments.saveAndFlush(AccountAssignmentEntity.builder()
            .virtualAccountId(account.getVirtualAccountId()).reservationId(reservationId)
            .assignedAt(DATE.minusDays(1).atStartOfDay(BusinessTime.JST).toInstant()).audit(Audit.by(ACTOR)).build());
        Files.createDirectories(INPUT);
        Files.write(properties.inputFile(DATE), file(number));

        Clock clock = Clock.fixed(DATE.atTime(3, 0).atZone(BusinessTime.JST).toInstant(), BusinessTime.JST);
        JobRunner runner = new JobRunner(leases, runs, tx, clock, log, LeasePolicy.STANDARD, scheduler,
            error -> false, () -> UUID.randomUUID().toString(), () -> UUID.randomUUID().toString(), List.of(body));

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
    }

    private static byte[] file(String accountNumber) {
        byte[][] records = new byte[4][200];
        for (byte[] record : records) {
            Arrays.fill(record, (byte) ' ');
        }
        put(records[0], 0, "101");
        put(records[0], 60, accountNumber);
        put(records[1], 0, "2000001270301");
        put(records[1], 19, "0000080000");
        put(records[1], 49, "TEST");
        put(records[2], 0, "8000001000000080000000000000000000000");
        put(records[3], 0, "9");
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
