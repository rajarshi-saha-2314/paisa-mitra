package com.paisamitra.ledger.commission;

import com.paisamitra.ledger.config.ClockConfig;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * An agent's view of their commission, read straight from their AGENT_COMMISSION_PAYABLE journal entries: accrual legs
 * (bill pays) show as positive, payout legs (monthly COMMISSION_PAYOUT into float) as negative.
 */
@Service
public class AgentCommissionService {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AgentCommissionService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record CommissionEntry(String reference, String type, String billerCode, long amountPaise, Instant at) {
    }

    public record CommissionSummary(long accruedPaise, long earnedThisMonthPaise, List<CommissionEntry> recent) {
    }

    @Transactional(readOnly = true)
    public CommissionSummary forAgent(UUID agentId, int limit) {
        Long accrued = jdbc.query("""
                select balance_paise * normal_sign from accounts
                where account_type = 'AGENT_COMMISSION_PAYABLE' and owner_id = ?""",
                rs -> rs.next() ? rs.getLong(1) : 0L, agentId);
        Instant monthStart = YearMonth.now(clock.withZone(ClockConfig.BUSINESS_ZONE)).atDay(1)
                .atStartOfDay(ClockConfig.BUSINESS_ZONE).toInstant();
        Long earned = jdbc.queryForObject("""
                select coalesce(sum(e.amount_paise * a.normal_sign), 0) from journal_entries e
                join accounts a on a.id = e.account_id
                where a.account_type = 'AGENT_COMMISSION_PAYABLE' and a.owner_id = ?
                  and e.amount_paise * a.normal_sign > 0 and e.created_at >= ?""",
                Long.class, agentId, Timestamp.from(monthStart));
        List<CommissionEntry> recent = jdbc.query("""
                select t.reference, t.type, t.biller_code, e.amount_paise * a.normal_sign, e.created_at
                from journal_entries e
                join accounts a on a.id = e.account_id
                join journals j on j.id = e.journal_id
                join transactions t on t.id = j.txn_id
                where a.account_type = 'AGENT_COMMISSION_PAYABLE' and a.owner_id = ?
                order by e.created_at desc, e.id desc limit ?""",
                (rs, i) -> new CommissionEntry(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4),
                        rs.getTimestamp(5).toInstant()),
                agentId, Math.clamp(limit, 1, 200));
        return new CommissionSummary(accrued == null ? 0 : accrued, earned == null ? 0 : earned, recent);
    }
}
