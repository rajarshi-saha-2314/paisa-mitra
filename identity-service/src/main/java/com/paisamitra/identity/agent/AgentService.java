package com.paisamitra.identity.agent;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.common.security.Role;
import com.paisamitra.identity.account.UserAccount;
import com.paisamitra.identity.account.UserAccountRepository;
import com.paisamitra.identity.agent.AgentDtos.AgentResponse;
import com.paisamitra.identity.agent.AgentDtos.CreateAgentRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class AgentService {

    private final UserAccountRepository accounts;
    private final AgentProfileRepository agents;
    private final PasswordEncoder passwordEncoder;
    private final AgentMapper mapper;

    public AgentService(UserAccountRepository accounts, AgentProfileRepository agents,
                        PasswordEncoder passwordEncoder, AgentMapper mapper) {
        this.accounts = accounts;
        this.agents = agents;
        this.passwordEncoder = passwordEncoder;
        this.mapper = mapper;
    }

    @Transactional
    public AgentResponse onboard(CreateAgentRequest request) {
        if (accounts.existsByLoginId(request.phone())) {
            throw loginIdTaken();
        }
        UserAccount account;
        try {
            // saveAndFlush so a concurrent duplicate hits the UNIQUE constraint HERE (catchable), not at commit.
            account = accounts.saveAndFlush(UserAccount.newStaffOrAgent(request.phone(),
                    passwordEncoder.encode(request.password()), Role.AGENT, request.fullName(), request.phone()));
        } catch (DataIntegrityViolationException e) {
            throw loginIdTaken();
        }
        String agentCode = "AG%06d".formatted(agents.nextAgentCodeNumber());
        AgentProfile profile = agents.save(new AgentProfile(account, agentCode, request.shopName(),
                request.pincode(), request.district(), request.state()));
        return mapper.toResponse(profile);
    }

    @Transactional(readOnly = true)
    public AgentResponse get(UUID agentId) {
        return agents.findById(agentId)
                .map(mapper::toResponse)
                .orElseThrow(() -> new PaisaMitraException(ErrorCode.AGENT_NOT_FOUND, "Agent not found"));
    }

    private static PaisaMitraException loginIdTaken() {
        return new PaisaMitraException(ErrorCode.LOGIN_ID_TAKEN, "This phone number is already registered");
    }
}
