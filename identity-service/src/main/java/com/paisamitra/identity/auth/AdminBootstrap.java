package com.paisamitra.identity.auth;

import com.paisamitra.common.security.Role;
import com.paisamitra.identity.account.UserAccount;
import com.paisamitra.identity.account.UserAccountRepository;
import com.paisamitra.identity.config.IdentityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Creates the first ADMIN from environment variables, but only if no ADMIN exists yet. This keeps credentials
 * out of migrations and source code, and makes restarts harmless.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserAccountRepository accounts;
    private final PasswordEncoder passwordEncoder;
    private final IdentityProperties.BootstrapAdmin config;

    public AdminBootstrap(UserAccountRepository accounts, PasswordEncoder passwordEncoder, IdentityProperties props) {
        this.accounts = accounts;
        this.passwordEncoder = passwordEncoder;
        this.config = props.bootstrapAdmin();
    }

    @Override
    public void run(ApplicationArguments args) {
        if (isBlank(config.login()) || isBlank(config.password())) {
            log.info("ADMIN bootstrap skipped (ADMIN_BOOTSTRAP_LOGIN/PASSWORD not set)");
            return;
        }
        if (accounts.existsByRole(Role.ADMIN)) {
            return;
        }
        if (config.password().length() < 8) {
            throw new IllegalStateException("ADMIN_BOOTSTRAP_PASSWORD must be at least 8 characters");
        }
        try {
            accounts.save(UserAccount.newStaffOrAgent(config.login(), passwordEncoder.encode(config.password()),
                    Role.ADMIN, "Platform Admin", null));
            log.info("Created bootstrap ADMIN account '{}'", config.login());
        } catch (DataIntegrityViolationException e) {
            log.info("Bootstrap ADMIN already created by another instance");   // two instances raced: fine
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
