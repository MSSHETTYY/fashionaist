package ai.fashionaist.identity;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;

/**
 * Seeds the demo accounts used in the demo journey. Idempotent: safe to run on every start,
 * and by the nightly demo-reset script.
 */
@Component
@Order(1)
@ConditionalOnProperty(name = "fashionaist.demo.seed", havingValue = "true")
class DemoAccountsSeeder implements ApplicationRunner {

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JdbcTemplate jdbc;
    private final String demoPassword;

    DemoAccountsSeeder(UserRepository users, PasswordEncoder encoder, JdbcTemplate jdbc,
                       @Value("${fashionaist.demo.password}") String demoPassword) {
        this.users = users;
        this.encoder = encoder;
        this.jdbc = jdbc;
        this.demoPassword = demoPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        UUID aurora = tenant("aurora-couture", "Aurora Couture");
        UUID saffron = tenant("saffron-threads", "Saffron Threads");

        seed("customer@fashionaist.demo", "Demo Customer", null, Set.of(Role.CUSTOMER));
        seed("retailer@aurora.demo", "Aurora Retail Team", aurora, Set.of(Role.RETAILER));
        seed("retailer@saffron.demo", "Saffron Retail Team", saffron, Set.of(Role.RETAILER));
        seed("admin@fashionaist.demo", "Platform Admin", null, Set.of(Role.ADMIN));
    }

    private UUID tenant(String slug, String name) {
        jdbc.update("INSERT INTO tenants (slug, name) VALUES (?, ?) ON CONFLICT (slug) DO NOTHING", slug, name);
        return jdbc.queryForObject("SELECT id FROM tenants WHERE slug = ?", UUID.class, slug);
    }

    private void seed(String email, String name, UUID tenantId, Set<Role> roles) {
        if (!users.existsByEmail(email)) {
            users.save(new User(email, encoder.encode(demoPassword), name, tenantId, roles));
        }
    }
}
