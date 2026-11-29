package com.paisamitra.identity.kyc;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface KycEventRepository extends JpaRepository<KycEvent, UUID> {

    List<KycEvent> findByCustomerIdOrderByCreatedAt(UUID customerId);
}
