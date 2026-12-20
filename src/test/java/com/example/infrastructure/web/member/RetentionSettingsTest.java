package com.example.infrastructure.web.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.domain.code.JobExecutionStatus;
import com.example.domain.job.JobId;
import com.example.domain.job.PurgeTarget;
import com.example.domain.job.RunStore;
import com.example.infrastructure.job.JobExecutionPurgeTarget;
import com.example.infrastructure.web.VisitorSession;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
    "app.security.csrf-secret=0123456789abcdef0123456789abcdef",
    "app.retention.departure-years=9",
    "app.retention.job-execution-years=2"
})
@AutoConfigureMockMvc
class RetentionSettingsTest extends LoginWebTestSupport {

    @Autowired PurgeTarget target;
    @Autowired RunStore runs;

    @Test
    void configuredDepartureRetentionAppearsOnBothWithdrawalPages() throws Exception {
        String password = "Passw0rd!";
        String address = "retention-" + UUID.randomUUID() + "@example.com";
        register(address, password);
        Visit visit = open("/members/withdrawal");
        var session = mvc.perform(login(visit, address, password)).andExpect(status().is3xxRedirection())
            .andReturn().getResponse().getCookie(VisitorSession.COOKIE_NAME);

        assertThat(mvc.perform(get("/members/withdrawal").cookie(session)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).contains("出発日から9年間保管され");
        assertThat(mvc.perform(get("/members/withdrawal/complete")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).contains("出発日から9年間保管します");
    }

    @Test
    void configuredJobRetentionChangesDeletionEligibility() {
        var record = runs.start(JobId.J160, LocalDate.of(2025, 6, 1), 1, null, 0, "test");
        runs.finish(record.id(), JobExecutionStatus.SUCCEEDED, "test");
        jdbc.update("UPDATE job_execution SET finished_at = ? WHERE job_execution_id = ?",
            Timestamp.from(Instant.parse("2025-06-01T00:00:00Z")), record.id());
        Instant asOf = Instant.parse("2026-12-07T00:00:00Z");

        target.purge(asOf, 1000);
        assertThat(runs.latest(JobId.J160, LocalDate.of(2025, 6, 1))).isPresent();
        new JobExecutionPurgeTarget(jdbc, 1).purge(asOf, 1000);
        assertThat(runs.latest(JobId.J160, LocalDate.of(2025, 6, 1))).isEmpty();
    }
}
