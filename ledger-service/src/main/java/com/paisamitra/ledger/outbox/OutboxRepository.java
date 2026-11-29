package com.paisamitra.ledger.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {

    /**
     * Oldest unpublished messages, locked. SKIP LOCKED lets several ledger instances relay in parallel without
     * ever publishing the same row at the same time.
     */
    @Query(value = """
            select * from outbox where published_at is null
            order by created_at limit :batch for update skip locked
            """, nativeQuery = true)
    List<OutboxEvent> lockUnpublished(@Param("batch") int batch);
}
