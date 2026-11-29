package com.paisamitra.settlement.payout;

import com.paisamitra.settlement.client.Clients.CommissionPayable;
import com.paisamitra.settlement.client.Clients.LedgerClient;
import com.paisamitra.settlement.client.Clients.PostingResult;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.batch.infrastructure.item.support.ListItemReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.UUID;

/**
 * CommissionPayoutJob (monthly): every agent's accrued commission becomes spendable float
 * (Dr AGENT_COMMISSION_PAYABLE / Cr AGENT_FLOAT, posted by the ledger with external_ref PAYOUT-agent-period).
 * Chunk-oriented: reader = agents with a balance, writer = post payout + record it. A rerun replays, never re-pays.
 * Job parameters: period (yyyy-MM), runId.
 */
@Configuration
public class CommissionPayoutJobConfig {

    public static final String JOB_NAME = "commissionPayoutJob";

    @Bean
    public Job commissionPayoutJob(JobRepository jobs, Step payoutStep) {
        return new JobBuilder(JOB_NAME, jobs).start(payoutStep).build();
    }

    @Bean
    public Step payoutStep(JobRepository jobs, PlatformTransactionManager tx, ListItemReader<CommissionPayable> payablesReader,
                           ItemWriter<CommissionPayable> payoutWriter) {
        return new StepBuilder("payCommissions", jobs)
                .<CommissionPayable, CommissionPayable>chunk(50, tx)
                .reader(payablesReader)
                .writer(payoutWriter)
                .build();
    }

    /** Snapshot of balances at step start: commission accrued after this moment waits for next month. */
    @Bean
    @StepScope
    public ListItemReader<CommissionPayable> payablesReader(LedgerClient ledger) {
        return new ListItemReader<>(ledger.commissionPayables());
    }

    @Bean
    @StepScope
    public ItemWriter<CommissionPayable> payoutWriter(LedgerClient ledger, JdbcTemplate jdbc,
                                                      @Value("#{jobParameters['period']}") String period) {
        return items -> {
            for (CommissionPayable p : items) {
                PostingResult posted = ledger.payout(p.agentId(), period, p.balancePaise());
                jdbc.update("""
                        insert into commission_payouts (id, agent_id, period, amount_paise, ledger_reference)
                        values (?, ?, ?, ?, ?) on conflict (agent_id, period) do nothing""",
                        UUID.randomUUID(), p.agentId(), period, posted.amountPaise(), posted.reference());
            }
        };
    }
}
