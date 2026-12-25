package com.krikbuzz.auth;

import com.krikbuzz.user.Role;
import com.krikbuzz.user.User;
import com.krikbuzz.user.UserRepository;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Creates the first admin from server-side configuration. No HTTP endpoint can create or promote one. */
@Component
public class AdminBootstrap implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final AuthService auth;
    private final UserRepository users;
    private final String email;
    private final String password;
    private final String fanEmail;
    private final String fanPassword;

    public AdminBootstrap(AuthService auth, UserRepository users,
                          @Value("${krikbuzz.admin.email}") String email,
                          @Value("${krikbuzz.admin.password}") String password,
                          @Value("${krikbuzz.demo-fan.email}") String fanEmail,
                          @Value("${krikbuzz.demo-fan.password}") String fanPassword) {
        this.auth = auth;
        this.users = users;
        this.email = email;
        this.password = password;
        this.fanEmail = fanEmail;
        this.fanPassword = fanPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        createAdmin();
        // An ordinary FAN whose password may be public, so that visitors can look around without signing up.
        if (!fanEmail.isBlank() && users.findByEmail(AuthService.normalize(fanEmail)).isEmpty()) {
            auth.createUser(fanEmail, fanPassword, "Demo Fan", Role.FAN);
            log.info("Created the demo fan account");
        }
    }

    private void createAdmin() {
        if (email.isBlank()) {
            return;
        }
        Optional<User> existing = users.findByEmail(AuthService.normalize(email));
        if (existing.isEmpty()) {
            if (password.length() < 12) {
                throw new IllegalStateException("ADMIN_PASSWORD must be at least 12 characters");
            }
            auth.createUser(email, password, "Admin", Role.ADMIN);
            log.info("Created the initial admin account");
        } else if (existing.get().getRole() != Role.ADMIN) {
            // Someone else may have signed up with this address, so it is not promoted automatically.
            log.error("ADMIN_EMAIL belongs to a non-admin account; no admin was created");
        }
    }
}
