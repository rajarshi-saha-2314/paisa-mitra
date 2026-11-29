package com.paisamitra.ledger.txn;

import com.paisamitra.common.events.BillerType;
import com.paisamitra.ledger.config.ClockConfig;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/** Creates transactions with human-readable references like TXN-20261129-000123 (Indian business date). */
@Component
public class TxnFactory {

    private final TransactionRepository transactions;
    private final TxnStateMachine stateMachine;
    private final Clock clock;

    public TxnFactory(TransactionRepository transactions, TxnStateMachine stateMachine, Clock clock) {
        this.transactions = transactions;
        this.stateMachine = stateMachine;
        this.clock = clock;
    }

    /** Must run inside a transaction. */
    public Transaction create(TxnType type, UUID agentId, UUID customerId, long amountPaise, UUID initiatedBy) {
        String date = LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE)).format(DateTimeFormatter.BASIC_ISO_DATE);
        String reference = "TXN-%s-%06d".formatted(date, transactions.nextReferenceNumber());
        Transaction txn = transactions.save(
                new Transaction(reference, type, agentId, customerId, amountPaise, initiatedBy, clock.instant()));
        stateMachine.recordCreated(txn);
        return txn;
    }

    /** Batch-driven postings carrying a unique business key. Must run inside a transaction. */
    public Transaction createExternal(TxnType type, UUID agentId, long amountPaise, String billerCode,
                                      String externalRef, UUID initiatedBy) {
        String date = LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE)).format(DateTimeFormatter.BASIC_ISO_DATE);
        String reference = "TXN-%s-%06d".formatted(date, transactions.nextReferenceNumber());
        Transaction txn = new Transaction(reference, type, agentId, null, amountPaise, initiatedBy, clock.instant());
        txn.setExternalRef(externalRef);
        if (billerCode != null) {
            txn.setBillerDetails(billerCode, null, null);
        }
        txn = transactions.saveAndFlush(txn);   // flush now: a duplicate external_ref fails HERE, inside the retry loop
        stateMachine.recordCreated(txn);
        return txn;
    }

    /** Must run inside a transaction. */
    public Transaction createBillPay(UUID agentId, UUID customerId, long amountPaise, String billerCode,
                                     BillerType billerType, String accountRef) {
        String date = LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE)).format(DateTimeFormatter.BASIC_ISO_DATE);
        String reference = "TXN-%s-%06d".formatted(date, transactions.nextReferenceNumber());
        Transaction txn = new Transaction(reference, TxnType.BILL_PAY, agentId, customerId, amountPaise, agentId,
                clock.instant());
        txn.setBillerDetails(billerCode, billerType, accountRef);
        txn = transactions.save(txn);
        stateMachine.recordCreated(txn);
        return txn;
    }
}
