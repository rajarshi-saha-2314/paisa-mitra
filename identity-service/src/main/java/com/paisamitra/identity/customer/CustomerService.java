package com.paisamitra.identity.customer;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.common.security.Role;
import com.paisamitra.identity.account.UserAccount;
import com.paisamitra.identity.account.UserAccountRepository;
import com.paisamitra.identity.agent.AgentProfileRepository;
import com.paisamitra.identity.biometric.BiometricAuthPort;
import com.paisamitra.identity.biometric.BiometricAuthPort.BiometricResult;
import com.paisamitra.identity.config.IdentityProperties;
import com.paisamitra.identity.customer.CustomerDtos.BiometricKycRequest;
import com.paisamitra.identity.customer.CustomerDtos.CustomerContactResponse;
import com.paisamitra.identity.customer.CustomerDtos.CustomerKycResponse;
import com.paisamitra.identity.customer.CustomerDtos.CustomerResponse;
import com.paisamitra.identity.customer.CustomerDtos.CustomerView;
import com.paisamitra.identity.customer.CustomerDtos.MaskedCustomerResponse;
import com.paisamitra.identity.customer.CustomerDtos.OnboardCustomerRequest;
import com.paisamitra.identity.kyc.KycEvent;
import com.paisamitra.identity.kyc.KycEventRepository;
import com.paisamitra.identity.kyc.KycMethod;
import com.paisamitra.identity.ratelimit.RedisRateLimiter;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Service
public class CustomerService {

    private final UserAccountRepository accounts;
    private final CustomerProfileRepository customers;
    private final AgentProfileRepository agents;
    private final KycEventRepository kycEvents;
    private final BiometricAuthPort biometric;
    private final RedisRateLimiter rateLimiter;
    private final CustomerMapper mapper;
    private final ApplicationEventPublisher events;
    private final IdentityProperties.Lookup lookupLimits;
    private final Clock clock;

    public CustomerService(UserAccountRepository accounts, CustomerProfileRepository customers,
                           AgentProfileRepository agents, KycEventRepository kycEvents, BiometricAuthPort biometric,
                           RedisRateLimiter rateLimiter, CustomerMapper mapper, ApplicationEventPublisher events,
                           IdentityProperties props, Clock clock) {
        this.accounts = accounts;
        this.customers = customers;
        this.agents = agents;
        this.kycEvents = kycEvents;
        this.biometric = biometric;
        this.rateLimiter = rateLimiter;
        this.mapper = mapper;
        this.events = events;
        this.lookupLimits = props.lookup();
        this.clock = clock;
    }

    /** Agent onboards a customer at MIN_KYC; the customer then sets their own MPIN via the OTP we send. */
    @Transactional
    public CustomerResponse onboard(UUID agentId, OnboardCustomerRequest request) {
        if (!agents.existsById(agentId)) {
            throw new PaisaMitraException(ErrorCode.AGENT_NOT_FOUND, "Agent not found");
        }
        if (accounts.existsByLoginId(request.phone())) {
            throw new PaisaMitraException(ErrorCode.LOGIN_ID_TAKEN, "This phone number is already registered");
        }
        UserAccount account;
        try {
            account = accounts.saveAndFlush(UserAccount.newCustomer(request.phone(), request.fullName()));
        } catch (DataIntegrityViolationException e) {
            throw new PaisaMitraException(ErrorCode.LOGIN_ID_TAKEN, "This phone number is already registered");
        }
        CustomerProfile profile = customers.save(new CustomerProfile(account, agentId, request.preferredLanguage()));
        kycEvents.save(new KycEvent(account.getId(), null, KycTier.MIN_KYC, KycMethod.ONBOARDING, agentId,
                clock.instant()));
        events.publishEvent(new CustomerOnboardedEvent(account.getId()));   // OTP sent after commit
        return mapper.toResponse(profile);
    }

    /** Counter lookup by phone: masked fields only, limited per caller so it can't be used to scrape customers. */
    @Transactional(readOnly = true)
    public MaskedCustomerResponse lookupByPhone(UUID callerId, String phone) {
        if (!rateLimiter.tryAcquire("lookup:" + callerId, lookupLimits.maxPerWindow(), lookupLimits.window())) {
            throw new PaisaMitraException(ErrorCode.LOOKUP_RATE_LIMITED,
                    "Too many customer lookups. Try again in a few minutes.");
        }
        return customers.findByAccountLoginId(phone)
                .map(MaskedCustomerResponse::of)
                .orElseThrow(CustomerService::notFound);
    }

    /**
     * Full details for OPS/ADMIN, the customer themselves and the agent who onboarded them;
     * any other agent gets the masked view.
     */
    @Transactional(readOnly = true)
    public CustomerView get(UUID customerId, UUID callerId, Role callerRole) {
        CustomerProfile profile = customers.findWithAccountByUserId(customerId).orElseThrow(CustomerService::notFound);
        boolean fullAccess = callerRole == Role.OPS || callerRole == Role.ADMIN
                || callerId.equals(customerId)
                || (callerRole == Role.AGENT && callerId.equals(profile.getOnboardedByAgent()));
        return fullAccess ? mapper.toResponse(profile) : MaskedCustomerResponse.of(profile);
    }

    /**
     * MIN_KYC -> FULL_KYC via Aadhaar biometric. The full Aadhaar number is passed to the biometric port and
     * then dropped: only the last 4 digits and the provider's reference ID are persisted.
     * (With a real provider this remote call would happen before opening the DB transaction.)
     */
    @Transactional
    public CustomerResponse upgradeWithBiometric(UUID agentId, UUID customerId, BiometricKycRequest request) {
        CustomerProfile profile = customers.findWithAccountByUserId(customerId).orElseThrow(CustomerService::notFound);
        if (profile.getKycTier() == KycTier.FULL_KYC) {
            throw new PaisaMitraException(ErrorCode.ALREADY_FULL_KYC, "Customer already has full KYC");
        }
        BiometricResult result = biometric.verify(request.aadhaarNumber(), request.biometricSample());
        if (!result.matched()) {
            throw new PaisaMitraException(ErrorCode.BIOMETRIC_MISMATCH, "Biometric verification failed");
        }
        profile.upgradeToFullKyc(request.last4(), result.referenceId(), clock.instant());
        kycEvents.save(new KycEvent(customerId, KycTier.MIN_KYC, KycTier.FULL_KYC, KycMethod.BIOMETRIC, agentId,
                clock.instant()));
        return mapper.toResponse(profile);
    }

    @Transactional(readOnly = true)
    public CustomerKycResponse kycStatus(UUID customerId) {
        return customers.findWithAccountByUserId(customerId)
                .map(p -> new CustomerKycResponse(p.getUserId(), p.getKycTier(), p.getAccount().getStatus()))
                .orElseThrow(CustomerService::notFound);
    }

    @Transactional(readOnly = true)
    public CustomerContactResponse contact(UUID customerId) {
        return customers.findWithAccountByUserId(customerId)
                .map(p -> new CustomerContactResponse(p.getUserId(), p.getAccount().getPhone(),
                        p.getAccount().getFullName(), p.getPreferredLanguage()))
                .orElseThrow(CustomerService::notFound);
    }

    private static PaisaMitraException notFound() {
        return new PaisaMitraException(ErrorCode.CUSTOMER_NOT_FOUND, "Customer not found");
    }
}
