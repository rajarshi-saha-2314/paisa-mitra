package com.paisamitra.ledger.txn;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface TxnStateHistoryRepository extends JpaRepository<TxnStateHistory, UUID> {
}
