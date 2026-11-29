package com.paisamitra.identity.otp;

import com.paisamitra.common.dto.Money;
import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.identity.account.AccountStatus;
import com.paisamitra.identity.account.UserAccount;
import com.paisamitra.identity.account.UserAccountRepository;
import com.paisamitra.common.security.Role;
import com.paisamitra.identity.agent.AgentProfile;
import com.paisamitra.identity.agent.AgentProfileRepository;
import com.paisamitra.identity.config.IdentityProperties;
import com.paisamitra.identity.otp.OtpStore.VerifyOutcome;
import com.paisamitra.identity.otp.sender.OtpSender;
import com.paisamitra.identity.ratelimit.RedisRateLimiter;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Issues and verifies one-time passwords.
 *
 * <p>Send: cooldown (30 s) -> rate limit (3 per 15 min) -> generate -> store HMAC only -> SMS.
 * <p>Verify: one atomic Redis script decides VERIFIED / INVALID / ATTEMPTS_EXCEEDED / ALREADY_USED /
 * EXPIRED / NOT_FOUND; this class maps each outcome to its API error.
 */
@Service
public class OtpService {

    /** MPIN setup isn't tied to a transaction, so it uses a fixed reference and zero amount. */
    public static final String MPIN_REFERENCE = "MPIN";

    private final OtpStore store;
    private final OtpHasher hasher;
    private final OtpCodeGenerator generator;
    private final OtpSender sender;
    private final RedisRateLimiter rateLimiter;
    private final UserAccountRepository accounts;
    private final AgentProfileRepository agents;
    private final IdentityProperties.Otp config;
    private final Clock clock;

    public OtpService(OtpStore store, OtpHasher hasher, OtpCodeGenerator generator, OtpSender sender,
                      RedisRateLimiter rateLimiter, UserAccountRepository accounts, AgentProfileRepository agents,
                      IdentityProperties props, Clock clock) {
        this.store = store;
        this.hasher = hasher;
        this.generator = generator;
        this.sender = sender;
        this.rateLimiter = rateLimiter;
        this.accounts = accounts;
        this.agents = agents;
        this.config = props.otp();
        this.clock = clock;
    }

    /** Cash-out consent OTP. The SMS states amount and agent so the customer knows what they're approving. */
    public OtpIssued sendCashOutOtp(UUID customerId, String referenceId, long amountPaise, UUID agentId) {
        Money.requirePositive(amountPaise, "amountPaise");
        UserAccount customer = activeCustomer(customerId);
        AgentProfile agent = agents.findById(agentId)
                .orElseThrow(() -> new PaisaMitraException(ErrorCode.AGENT_NOT_FOUND, "Agent not found"));

        return issue(customer, new OtpKey(OtpPurpose.CASH_OUT, customerId, referenceId), amountPaise,
                otp -> "PaisaMitra: OTP " + otp + " to WITHDRAW " + Money.formatRupees(amountPaise)
                        + " at agent " + agent.getAgentCode() + " (" + agent.getShopName() + "). Valid "
                        + config.ttl().toMinutes() + " min. Share it only if you are withdrawing cash now.");
    }

    /** MPIN setup/reset OTP, sent to the customer's own phone. The agent never sees it. */
    public OtpIssued sendMpinSetupOtp(UUID customerId) {
        UserAccount customer = activeCustomer(customerId);
        return issue(customer, new OtpKey(OtpPurpose.MPIN_SETUP, customerId, MPIN_REFERENCE), 0L,
                otp -> "PaisaMitra: OTP " + otp + " to set your MPIN. Valid " + config.ttl().toMinutes()
                        + " min. Never share it with anyone, including your agent.");
    }

    /** Verifies and consumes an OTP, or throws the precise reason it can't be used. */
    public void verify(OtpKey key, long amountPaise, String otp) {
        VerifyOutcome outcome = store.verify(key, hasher.mac(key, amountPaise, otp), config.maxAttempts(),
                config.stateTtl());
        switch (outcome.status()) {
            case VERIFIED -> { /* consumed */ }
            case INVALID -> throw new PaisaMitraException(ErrorCode.OTP_INVALID, "The OTP is incorrect",
                    Map.of("attemptsRemaining", outcome.attemptsRemaining()));
            case ATTEMPTS_EXCEEDED -> throw new PaisaMitraException(ErrorCode.OTP_ATTEMPTS_EXCEEDED,
                    "Too many wrong attempts. Request a new OTP.");
            case ALREADY_USED -> throw new PaisaMitraException(ErrorCode.OTP_ALREADY_USED,
                    "This OTP has already been used");
            case EXPIRED -> throw new PaisaMitraException(ErrorCode.OTP_EXPIRED,
                    "This OTP has expired. Request a new one.");
            case NOT_FOUND -> throw new PaisaMitraException(ErrorCode.OTP_NOT_FOUND,
                    "No OTP was issued for this request");
        }
    }

    private OtpIssued issue(UserAccount customer, OtpKey key, long amountPaise,
                            java.util.function.Function<String, String> message) {
        String scope = key.purpose() + ":" + key.customerId();
        if (!rateLimiter.tryStartCooldown("otp:cooldown:" + scope, config.resendGap())) {
            throw new PaisaMitraException(ErrorCode.OTP_RESEND_TOO_SOON,
                    "Please wait " + config.resendGap().toSeconds() + " seconds before requesting another OTP");
        }
        if (!rateLimiter.tryAcquire("otp:sends:" + scope, config.maxSends(), config.sendWindow())) {
            throw new PaisaMitraException(ErrorCode.OTP_RATE_LIMITED, "Too many OTP requests. Try again later.");
        }

        String otp = generator.next();
        store.save(key, hasher.mac(key, amountPaise, otp), config.ttl(), config.stateTtl());
        sender.send(customer.getPhone(), message.apply(otp));

        Instant now = clock.instant();
        return new OtpIssued(now.plus(config.ttl()), now.plus(config.resendGap()));
    }

    private UserAccount activeCustomer(UUID customerId) {
        UserAccount account = accounts.findById(customerId)
                .filter(a -> a.getRole() == Role.CUSTOMER)
                .orElseThrow(() -> new PaisaMitraException(ErrorCode.CUSTOMER_NOT_FOUND, "Customer not found"));
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new PaisaMitraException(ErrorCode.ACCOUNT_SUSPENDED, "Customer account is suspended");
        }
        return account;
    }

    public record OtpIssued(Instant expiresAt, Instant resendAvailableAt) {
    }
}
