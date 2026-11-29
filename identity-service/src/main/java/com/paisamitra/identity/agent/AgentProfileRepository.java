package com.paisamitra.identity.agent;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.UUID;

public interface AgentProfileRepository extends JpaRepository<AgentProfile, UUID> {

    /** Database sequence: gap-tolerant, concurrency-safe numbering for AG000001-style codes. */
    @Query(value = "select nextval('agent_code_seq')", nativeQuery = true)
    long nextAgentCodeNumber();
}
