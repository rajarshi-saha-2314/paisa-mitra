package com.paisamitra.biller.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BillerPaymentRepository extends JpaRepository<BillerPayment, UUID> {

    Optional<BillerPayment> findByTxnId(UUID txnId);

    /** Row lock: two deliveries of the same message can't both decide to call the biller. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from BillerPayment p where p.txnId = :txnId")
    Optional<BillerPayment> findByTxnIdForUpdate(@Param("txnId") UUID txnId);

    /** First delivery creates the row; a concurrent duplicate's insert is a no-op (ON CONFLICT DO NOTHING). */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            insert into biller_payments (id, txn_id, reference, biller_code, account_ref, amount_paise, status,
                                         created_at, updated_at)
            values (:id, :txnId, :reference, :billerCode, :accountRef, :amount, :status, :now, :now)
            on conflict (txn_id) do nothing
            """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("txnId") UUID txnId, @Param("reference") String reference,
                       @Param("billerCode") String billerCode, @Param("accountRef") String accountRef,
                       @Param("amount") long amount, @Param("status") String status, @Param("now") Instant now);

    List<BillerPayment> findByStatusOrderByCreatedAtDesc(PaymentStatus status, Pageable pageable);

    List<BillerPayment> findByStuckTrueOrderByCreatedAtDesc(Pageable pageable);

    long countByStatus(PaymentStatus status);

    long countByStuckTrue();
}
