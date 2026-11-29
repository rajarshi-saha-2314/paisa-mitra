package com.paisamitra.identity.agent;

import com.paisamitra.identity.agent.AgentDtos.AgentResponse;
import com.paisamitra.identity.agent.AgentDtos.CreateAgentRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agents")
public class AgentController {

    private final AgentService agentService;

    public AgentController(AgentService agentService) {
        this.agentService = agentService;
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<AgentResponse> onboard(@Valid @RequestBody CreateAgentRequest request) {
        AgentResponse agent = agentService.onboard(request);
        return ResponseEntity.created(URI.create("/api/v1/agents/" + agent.id())).body(agent);
    }

    /** authentication.name is the JWT subject (user id): an agent may read their own record. */
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'OPS') or #id.toString() == authentication.name")
    public AgentResponse get(@PathVariable UUID id) {
        return agentService.get(id);
    }
}
