package ai.fashionaist.analytics;

import ai.fashionaist.shared.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Retailer Studio analytics, tenant-scoped (RETAILER role via /api/v1/retailer/**).
 * Demand comes from what customers design across the platform; supply is this tenant's catalogue.
 * The gap between them is the B2B insight: "312 customers designed a sage-green A-line, you stock 2".
 */
@RestController
public class RetailerAnalyticsController {

    private final JdbcClient jdbc;

    public RetailerAnalyticsController(JdbcTemplate jdbcTemplate) {
        this.jdbc = JdbcClient.create(jdbcTemplate);
    }

    public record Count(String key, long count) {
    }

    public record DemandGap(String colourName, String colourHex, String silhouette, String garment, long designs,
                            long youStock, String insight) {
    }

    public record Dashboard(boolean includesSeeded, Map<String, Long> kpis, Map<String, Long> ordersByStatus,
                            List<DemandGap> demand, List<Count> topColours, List<Count> topSilhouettes,
                            List<Count> topFabrics, List<Count> topSearches, List<Count> topViewed) {
    }

    @GetMapping("/api/v1/retailer/analytics")
    public Dashboard analytics(@RequestParam(defaultValue = "true") boolean includeSeeded, @AuthenticationPrincipal Jwt jwt) {
        UUID tenant = CurrentUser.of(jwt).requireTenant();
        String seeded = includeSeeded ? "" : " AND NOT is_seeded";
        String window = " AND created_at > now() - interval '30 days'";

        Map<String, Long> kpis = new LinkedHashMap<>();
        kpis.put("activeProducts", count("SELECT count(*) FROM products WHERE tenant_id = ? AND active", tenant));
        kpis.put("productViews30d", count("SELECT count(*) FROM analytics_events WHERE type = 'PRODUCT_VIEWED' AND tenant_id = ?" + window + seeded, tenant));
        kpis.put("designsSaved30d", count("SELECT count(*) FROM analytics_events WHERE type = 'DESIGN_SAVED'" + window + seeded));
        kpis.put("searches30d", count("SELECT count(*) FROM analytics_events WHERE type = 'SEARCH'" + window + seeded));
        kpis.put("openOrders", count("SELECT count(*) FROM orders WHERE tenant_id = ? AND status IN ('SUBMITTED','UNDER_REVIEW')", tenant));

        Map<String, Long> orders = new LinkedHashMap<>();
        jdbc.sql("SELECT status, count(*) AS n FROM orders WHERE tenant_id = ? GROUP BY status ORDER BY status").param(tenant)
                .query((rs, i) -> orders.put(rs.getString("status"), rs.getLong("n"))).list();

        // Aggregate demand first (CTE), then look up this tenant's stock per row: Postgres does not let a
        // correlated subquery reference grouped JSON expressions of the outer query directly.
        List<DemandGap> demand = jdbc.sql("""
                        WITH d AS (
                            SELECT payload->>'colourName' AS colour, max(payload->>'colourHex') AS hex,
                                   payload->>'silhouette' AS silhouette, payload->>'garment' AS garment, count(*) AS designs
                            FROM analytics_events
                            WHERE type = 'DESIGN_SAVED' AND created_at > now() - interval '30 days'""" + seeded + """

                            GROUP BY 1, 3, 4 ORDER BY designs DESC LIMIT 6)
                        SELECT d.*, (SELECT count(*) FROM products p WHERE p.tenant_id = ? AND p.active
                                       AND p.colour_name = d.colour AND p.silhouette = d.silhouette
                                       AND p.garment = d.garment) AS stock
                        FROM d ORDER BY d.designs DESC""")
                .param(tenant)
                .query((rs, i) -> {
                    long designs = rs.getLong("designs");
                    long stock = rs.getLong("stock");
                    String sil = rs.getString("silhouette").toLowerCase().replace('_', '-');
                    String garment = rs.getString("garment").toLowerCase();
                    String insight = designs + " customer designs were a " + rs.getString("colour") + " " + sil + " " + garment
                            + " this month; you stock " + stock + (stock == 0 ? ". An untapped gap." : ".");
                    return new DemandGap(rs.getString("colour"), rs.getString("hex"), rs.getString("silhouette"),
                            rs.getString("garment"), designs, stock, insight);
                }).list();

        return new Dashboard(includeSeeded, kpis, orders, demand,
                top("payload->>'colourName'", "DESIGN_SAVED", seeded, null),
                top("payload->>'silhouette'", "DESIGN_SAVED", seeded, null),
                top("payload->>'fabric'", "DESIGN_SAVED", seeded, null),
                top("payload->>'query'", "SEARCH", seeded, null),
                topViewed(tenant, seeded));
    }

    private List<Count> top(String expr, String type, String seeded, UUID tenant) {
        return jdbc.sql("SELECT " + expr + " AS k, count(*) AS n FROM analytics_events WHERE type = ? AND created_at > now() - interval '30 days'"
                        + seeded + " AND " + expr + " IS NOT NULL GROUP BY 1 ORDER BY n DESC, k LIMIT 6")
                .param(type).query((rs, i) -> new Count(rs.getString("k"), rs.getLong("n"))).list();
    }

    private List<Count> topViewed(UUID tenant, String seeded) {
        return jdbc.sql("""
                        SELECT p.name AS k, count(*) AS n FROM analytics_events e
                        JOIN products p ON p.id = CAST(e.payload->>'productId' AS uuid)
                        WHERE e.type = 'PRODUCT_VIEWED' AND e.tenant_id = ? AND e.created_at > now() - interval '30 days'"""
                        + seeded.replace("is_seeded", "e.is_seeded") + " GROUP BY p.name ORDER BY n DESC, k LIMIT 6")
                .param(tenant).query((rs, i) -> new Count(rs.getString("k"), rs.getLong("n"))).list();
    }

    private long count(String sql, Object... args) {
        return jdbc.sql(sql).params(args).query(Long.class).single();
    }
}
