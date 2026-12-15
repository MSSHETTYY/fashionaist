package ai.fashionaist.analytics;

import ai.fashionaist.shared.Colours;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Labelled demo data (is_seeded = true) so the retailer dashboard is not empty on day one.
 * The dashboard shows an "Includes demo data" chip and can hide these rows: never fake numbers
 * passed off as real.
 */
@Component
@Order(3)
@ConditionalOnProperty(name = "fashionaist.demo.seed", havingValue = "true")
class AnalyticsSeeder implements ApplicationRunner {

    private final JdbcTemplate jdbc;

    AnalyticsSeeder(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        Random rnd = new Random(7);
        Instant now = Instant.now();
        if (!hasSeeded("DESIGN_SAVED")) {
            seedDesigns(rnd, now);
        }
        // Views point at products, so they are re-seeded whenever the demo catalogue is replaced.
        if (!hasSeeded("PRODUCT_VIEWED")) {
            List<UUID[]> products = jdbc.query("SELECT id, tenant_id FROM products WHERE active",
                    (rs, i) -> new UUID[]{rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)});
            for (int i = 0; i < 600 && !products.isEmpty(); i++) {
                UUID[] p = products.get(rnd.nextInt(products.size()));
                insert("PRODUCT_VIEWED", p[1], "{\"productId\":\"" + p[0] + "\"}", now.minus(rnd.nextInt(30 * 24), ChronoUnit.HOURS));
            }
        }
        if (!hasSeeded("SEARCH")) {
            String[] queries = {"sage green lehenga for sangeet", "red bridal lehenga under 20000", "blush gown for engagement",
                    "navy mermaid gown", "cotton gown for day wedding", "emerald velvet lehenga winter"};
            for (int i = 0; i < 90; i++) {
                insert("SEARCH", null, "{\"query\":\"" + queries[rnd.nextInt(queries.length)] + "\"}",
                        now.minus(rnd.nextInt(30 * 24), ChronoUnit.HOURS));
            }
        }
    }

    private boolean hasSeeded(String type) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM analytics_events WHERE is_seeded AND type = ?", Integer.class, type);
        return n != null && n > 0;
    }

    private void seedDesigns(Random rnd, Instant now) {
        // Skewed demand: sage-green A-lines and blush ball gowns are "trending".
        String[][] trends = {{"sage green", "A_LINE", "GOWN"}, {"blush pink", "BALL_GOWN", "GOWN"},
                {"emerald", "A_LINE", "LEHENGA"}, {"maroon", "BALL_GOWN", "LEHENGA"}, {"midnight navy", "MERMAID", "GOWN"}};
        String[] fabrics = {"SILK", "SATIN", "CHIFFON", "VELVET", "COTTON"};
        String[] silhouettes = {"A_LINE", "BALL_GOWN", "MERMAID", "SHEATH", "EMPIRE"};
        for (int i = 0; i < 260; i++) {
            String colour;
            String silhouette;
            String garment;
            if (rnd.nextDouble() < 0.55) {
                String[] t = trends[Math.min(trends.length - 1, (int) Math.floor(Math.abs(rnd.nextGaussian()) * 1.6))];
                colour = t[0];
                silhouette = t[1];
                garment = t[2];
            } else {
                colour = Colours.PALETTE.get(rnd.nextInt(Colours.PALETTE.size() - 3)).name();
                garment = rnd.nextDouble() < 0.6 ? "GOWN" : "LEHENGA";
                silhouette = garment.equals("LEHENGA") ? (rnd.nextBoolean() ? "A_LINE" : "BALL_GOWN") : silhouettes[rnd.nextInt(5)];
            }
            String hex = Colours.PALETTE.stream().filter(c -> c.name().equals(colour)).findFirst().orElseThrow().hex();
            String payload = "{\"designId\":\"" + UUID.randomUUID() + "\",\"garment\":\"" + garment + "\",\"silhouette\":\""
                    + silhouette + "\",\"fabric\":\"" + fabrics[rnd.nextInt(5)] + "\",\"colourName\":\"" + colour
                    + "\",\"colourHex\":\"" + hex + "\"}";
            insert("DESIGN_SAVED", null, payload, now.minus(rnd.nextInt(30 * 24), ChronoUnit.HOURS));
        }
    }

    private void insert(String type, UUID tenant, String payload, Instant at) {
        jdbc.update("INSERT INTO analytics_events (type, tenant_id, payload, is_seeded, created_at) VALUES (?, ?, CAST(? AS jsonb), true, ?)",
                type, tenant, payload, Timestamp.from(at));
    }
}
