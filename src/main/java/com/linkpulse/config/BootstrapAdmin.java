package com.linkpulse.config;

import com.linkpulse.auth.AuthService;
import com.linkpulse.user.Role;
import com.linkpulse.user.User;
import com.linkpulse.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Optional admin bootstrapping for local/demo environments. Disabled unless both email and password are configured.
 */
@Component
public class BootstrapAdmin implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdmin.class);

    private final AppProperties properties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public BootstrapAdmin(AppProperties properties, UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        String rawEmail = properties.getBootstrapAdmin().getEmail();
        String password = properties.getBootstrapAdmin().getPassword();
        if (rawEmail == null || rawEmail.isBlank() || password == null || password.isBlank()) {
            return;
        }
        if (password.length() < 8) {
            log.warn("Skipping admin bootstrap: password must be at least 8 characters");
            return;
        }
        String email = AuthService.normalizeEmail(rawEmail);
        if (userRepository.existsByEmail(email)) {
            return;
        }
        userRepository.save(new User(email, passwordEncoder.encode(password), Role.ADMIN));
        log.info("Bootstrapped ADMIN account {}", email);
    }
}
