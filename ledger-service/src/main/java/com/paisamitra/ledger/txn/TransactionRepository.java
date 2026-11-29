package com.paisamitra.ledger.txn;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, UUID> {

    Optional<Transaction> findByReference(String reference);

    Optional<Transaction> findByExternalRef(String externalRef);

    /** Completed bill payments of one biller initiated in [from, to): the ledger side of reconciliation. */
    @Query("""
            select t from Transaction t
            where t.type = com.paisamitra.ledger.txn.TxnType.BILL_PAY
              and t.state = com.paisamitra.ledger.txn.TxnState.COMPLETED
              and t.billerCode = :billerCode and t.createdAt >= :from and t.createdAt < :to
            order by t.createdAt
            """)
    List<Transaction> completedBillPayments(@Param("billerCode") String billerCode, @Param("from") Instant from,
                                            @Param("to") Instant to);

    Page<Transaction> findByAgentIdOrderByCreatedAtDesc(UUID agentId, Pageable pageable);

    Page<Transaction> findByCustomerIdOrderByCreatedAtDesc(UUID customerId, Pageable pageable);

    Page<Transaction> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Query(value = "select nextval('txn_reference_seq')", nativeQuery = true)
    long nextReferenceNumber();

    /** Today's completed cash-outs for a customer (daily KYC limit). */
    @Query("""
            select coalesce(sum(t.amountPaise), 0) from Transaction t
            where t.customerId = :customerId and t.type = com.paisamitra.ledger.txn.TxnType.CASH_OUT
              and t.state = com.paisamitra.ledger.txn.TxnState.COMPLETED and t.createdAt >= :since
            """)
    long sumCompletedCashOutsSince(@Param("customerId") UUID customerId, @Param("since") Instant since);

    @Query("select h from TxnStateHistory h where h.txnId = :txnId order by h.createdAt")
    List<TxnStateHistory> historyOf(@Param("txnId") UUID txnId);
}
