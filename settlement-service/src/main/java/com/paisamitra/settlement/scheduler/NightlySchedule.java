package com.paisamitra.settlement.scheduler;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;

/**
 * Cron triggers in Indian time. Recon (01:00) runs well before settlement (03:00), because settlement pays only what
 * recon MATCHED. Disabled in tests via paisamitra.scheduler.enabled=false.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "paisamitra.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
public class NightlySchedule {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final JobRunner runner;

    public NightlySchedule(JobRunner runner) {
        this.runner = runner;
    }

    @Scheduled(cron = "0 0 1 * * *", zone = "Asia/Kolkata")
    public void reconcileYesterday() {
        runner.reconcile(LocalDate.now(IST).minusDays(1));
    }

    @Scheduled(cron = "0 0 3 * * *", zone = "Asia/Kolkata")
    public void settleYesterday() {
        runner.settle(LocalDate.now(IST).minusDays(1));
    }

    @Scheduled(cron = "0 0 4 1 * *", zone = "Asia/Kolkata")
    public void payLastMonthsCommission() {
        runner.payout(YearMonth.now(IST).minusMonths(1));
    }
}
