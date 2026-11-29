package com.paisamitra.identity.agent;

import com.paisamitra.identity.account.AccountStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** Request/response bodies for /api/v1/agents. */
public final class AgentDtos {

    private AgentDtos() {
    }

    public record CreateAgentRequest(
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Pattern(regexp = "^\\+91[6-9][0-9]{9}$",
                    message = "must be a valid Indian mobile number (+91XXXXXXXXXX)") String phone,
            @NotBlank @Size(min = 8, max = 72, message = "must be 8 to 72 characters") String password,
            @NotBlank @Size(max = 120) String shopName,
            @NotBlank @Pattern(regexp = "^[1-9][0-9]{5}$", message = "must be a 6-digit pincode") String pincode,
            @NotBlank @Size(max = 80) String district,
            @NotBlank @Size(max = 80) String state) {

        @Override
        public String toString() {
            return "CreateAgentRequest[fullName=" + fullName + ", phone=" + phone + ", password=***, shopName="
                    + shopName + ", pincode=" + pincode + ", district=" + district + ", state=" + state + "]";
        }
    }

    public record AgentResponse(
            UUID id,
            String agentCode,
            String fullName,
            String phone,
            String shopName,
            String pincode,
            String district,
            String state,
            AccountStatus status,
            Instant createdAt) {
    }
}
