package com.paisamitra.settlement.settlement;

import com.paisamitra.settlement.client.Clients.LedgerClient;
import com.paisamitra.settlement.client.Clients.PostingResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.sql.Date;
import java.time.LocalDate;
import java.util.UUID;

/**
 * SettlementJob: for a business day, pay each biller ONLY what reconciliation MATCHED
 * (Dr BILLER_PAYABLE(biller) / Cr BANK_SETTLEMENT, posted by the ledger). Exceptions stay in BILLER_PAYABLE until ops
 * resolve them: we never pay a biller for a payment it doesn't confirm.
 * <p>Idempotent twice over: the settlements table (one row per biller/day) and the ledger's external_ref.
 * Job parameters: businessDate (yyyy-MM-dd), runId.
 */
@Configuration
public class SettlementJobConfig {

    public static final String JOB_NAME = "settlementJob";
    private static final Logger log = LoggerFactory.getLogger(SettlementJobConfig.class);

    @Bean
    public Job settlementJob(JobRepository jobs, Step settleBillersStep) {
        return new JobBuilder(JOB_NAME, jobs).start(settleBillersStep).build();
    }

    @Bean
    public Step settleBillersStep(JobRepository jobs, PlatformTransactionManager tx, JdbcTemplate jdbc,
                                  LedgerClient ledger) {
        Tasklet settle = (contribution, chunk) -> {
            LocalDate day = LocalDate.parse((String) chunk.getStepContext().getJobParameters().get("businessDate"));
            jdbc.query("""
                    select biller_code, coalesce(sum(our_amount_paise), 0), count(*) from recon_items
                    where business_date = ? and result = 'MATCHED' group by biller_code order by biller_code""",
                    rs -> {
                        String biller = rs.getString(1);
                        long matched = rs.getLong(2);
                        int count = rs.getInt(3);
                        Integer already = jdbc.queryForObject(
                                "select count(*) from settlements where biller_code = ? and business_date = ?",
                                Integer.class, biller, Date.valueOf(day));
                        if (matched <= 0 || (already != null && already > 0)) {
                            return;   // nothing to pay, or already settled by an earlier run
                        }
                        PostingResult posted = ledger.settle(biller, day, matched);
                        jdbc.update("""
                                insert into settlements (id, biller_code, business_date, amount_paise, matched_count, ledger_reference)
                                values (?, ?, ?, ?, ?, ?) on conflict (biller_code, business_date) do nothing""",
                                UUID.randomUUID(), biller, Date.valueOf(day), matched, count, posted.reference());
                        contribution.incrementWriteCount(1);
                        log.info("Settled {} for {}: {} paise across {} matched payments (ledger {})", biller, day,
                                matched, count, posted.reference());
                    }, Date.valueOf(day));
            return RepeatStatus.FINISHED;
        };
        return new StepBuilder("settleBillers", jobs).tasklet(settle, tx).build();
    }
}
