package com.paisamitra.identity.agent;

import com.paisamitra.identity.account.UserAccount;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.UUID;

/** Agent-specific details; shares its primary key with the agent's {@link UserAccount}. */
@Entity
@Table(name = "agent_profiles")
public class AgentProfile {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private UserAccount account;

    @Column(name = "agent_code", nullable = false, unique = true, updatable = false)
    private String agentCode;

    @Column(name = "shop_name", nullable = false)
    private String shopName;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 6)
    private String pincode;

    @Column(nullable = false)
    private String district;

    @Column(nullable = false)
    private String state;

    protected AgentProfile() {
    }

    public AgentProfile(UserAccount account, String agentCode, String shopName, String pincode, String district,
                        String state) {
        this.account = account;
        this.agentCode = agentCode;
        this.shopName = shopName;
        this.pincode = pincode;
        this.district = district;
        this.state = state;
    }

    public UUID getUserId() {
        return userId;
    }

    public UserAccount getAccount() {
        return account;
    }

    public String getAgentCode() {
        return agentCode;
    }

    public String getShopName() {
        return shopName;
    }

    public String getPincode() {
        return pincode;
    }

    public String getDistrict() {
        return district;
    }

    public String getState() {
        return state;
    }
}
