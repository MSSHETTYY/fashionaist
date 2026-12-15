package ai.fashionaist.analytics;

import ai.fashionaist.design.Design;
import ai.fashionaist.design.DesignSpec;
import ai.fashionaist.shared.Colours;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;

/** Append-only event log. Real events have is_seeded = false; the demo seeder sets it true. */
@Service
public class AnalyticsService {

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public AnalyticsService(JdbcTemplate jdbcTemplate, ObjectMapper json) {
        this.jdbc = JdbcClient.create(jdbcTemplate);
        this.json = json;
    }

    public void record(String type, UUID userId, UUID tenantId, Map<String, ?> payload) {
        jdbc.sql("INSERT INTO analytics_events (type, user_id, tenant_id, payload) VALUES (?, ?, ?, CAST(? AS jsonb))")
                .params(type, userId, tenantId, json.writeValueAsString(payload)).update();
    }

    /** Every saved version is a demand signal: what customers actually design. */
    @EventListener
    public void onDesignSaved(Design.Saved event) {
        record("DESIGN_SAVED", event.design().ownerId(), null, designPayload(event.design().id(), event.design().spec()));
    }

    public static Map<String, String> designPayload(UUID designId, DesignSpec s) {
        Colours.Named colour = Colours.nearest(s.palette().primary());
        return Map.of("designId", designId.toString(), "garment", s.garment().name(), "silhouette", s.silhouette().name(),
                "fabric", s.fabric().name(), "colourName", colour.name(), "colourHex", colour.hex());
    }
}
