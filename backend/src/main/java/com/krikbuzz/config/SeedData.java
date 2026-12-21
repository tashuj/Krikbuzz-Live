package com.krikbuzz.config;

import com.krikbuzz.domain.MatchEntity;
import com.krikbuzz.domain.UserEntity;
import com.krikbuzz.repo.MatchRepository;
import com.krikbuzz.repo.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Idempotent seed on startup: admin + fan users and the always-live `demo` match. */
@Component
@Order(1)
public class SeedData implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(SeedData.class);
    private final UserRepository users;
    private final MatchRepository matches;
    private final PasswordEncoder encoder;
    private final AppProps props;

    public SeedData(UserRepository users, MatchRepository matches, PasswordEncoder encoder, AppProps props) {
        this.users = users; this.matches = matches; this.encoder = encoder; this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        seedUser(props.seed().adminEmail(), props.seed().adminPassword(), "Admin", "admin");
        seedUser(props.seed().fanEmail(), props.seed().fanPassword(), "Demo Fan", "fan");
        if (!matches.existsById("demo")) {
            MatchEntity m = new MatchEntity();
            m.id = "demo"; m.title = "India vs Australia (Live Demo)";
            m.teamA = "India"; m.teamB = "Australia"; m.oversLimit = props.sim().overs();
            matches.save(m);
            log.info("Seeded demo match with {} overs per innings", m.oversLimit);
        }
    }

    private void seedUser(String email, String password, String name, String role) {
        if (users.findByEmailIgnoreCase(email).isPresent()) return;
        UserEntity u = new UserEntity();
        u.email = email.toLowerCase(); u.name = name; u.role = role; u.passwordHash = encoder.encode(password);
        users.save(u);
        log.info("Seeded {} user {}", role, email);
    }
}
