package ai.fashionaist.gamification;

import ai.fashionaist.design.Design;
import ai.fashionaist.design.DesignRepository;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.*;

/**
 * XP is an append-only ledger with a deterministic idempotency key per reward, protected by a
 * unique constraint: a retry, double click or replayed request is a no-op that returns the
 * original outcome. Levels and badges are derived from the ledger, never sent by a client.
 */
@Service
public class GamificationService {

    public static final int DESIGN_SAVED_XP = 10;
    static final int[] LEVEL_XP = {0, 100, 250, 500, 900, 1500};
    static final String[] LEVEL_NAMES = {"Sketcher", "Seamstress", "Stylist", "Designer", "Couturier", "Icon"};

    public record Challenge(String id, String title, String description, int xpReward, Map<String, Object> rule) {
    }

    public record Completion(String challengeId, boolean completed, boolean alreadyClaimed, int xpAwarded, String reason) {
    }

    public record ChallengeStatus(String id, String title, String description, int xpReward, boolean completed) {
    }

    public record Badge(String id, String name, String description, boolean earned) {
    }

    public record Profile(int xp, int level, String levelName, int nextLevelXp, double progress,
                          List<Badge> badges, List<ChallengeStatus> challenges, List<LedgerEntry> recent) {
    }

    public record LedgerEntry(int amount, String reason, java.time.Instant at) {
    }

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final DesignRepository designs;

    public GamificationService(JdbcTemplate jdbcTemplate, ObjectMapper json, DesignRepository designs) {
        this.jdbc = JdbcClient.create(jdbcTemplate);
        this.json = json;
        this.designs = designs;
    }

    /** Inserts once per (user, key). Returns true if this call created the entry. */
    boolean award(UUID user, int amount, String reason, String sourceType, String sourceId, String key) {
        return jdbc.sql("""
                        INSERT INTO xp_transactions (user_id, amount, reason, source_type, source_id, idempotency_key)
                        VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (user_id, idempotency_key) DO NOTHING""")
                .params(user, amount, reason, sourceType, sourceId, key).update() == 1;
    }

    @EventListener
    public void onDesignSaved(Design.Saved event) {
        if (event.created()) {
            Design d = event.design();
            award(d.ownerId(), DESIGN_SAVED_XP, "Saved a design", "DESIGN", d.id().toString(), "DESIGN_SAVED:" + d.id());
        }
    }

    public List<Challenge> challenges() {
        return jdbc.sql("SELECT id, title, description, xp_reward, rule::text AS rule FROM challenges WHERE active ORDER BY xp_reward")
                .query((rs, i) -> new Challenge(rs.getString("id"), rs.getString("title"), rs.getString("description"),
                        rs.getInt("xp_reward"), json.readValue(rs.getString("rule"), MAP)))
                .list();
    }

    /** The server loads the design and runs the rule; only a pass writes XP, at most once per challenge. */
    @Transactional
    public Completion complete(UUID user, String challengeId, UUID designId) {
        Challenge c = challenges().stream().filter(x -> x.id().equals(challengeId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Challenge not found"));
        Design design = designs.findOwned(designId, user)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Design not found"));
        String key = "CHALLENGE:" + c.id();
        if (claimed(user, key)) {
            return new Completion(c.id(), true, true, 0, "Already completed. XP is awarded once per challenge.");
        }
        ChallengeEvaluator.Result result = ChallengeEvaluator.evaluate(c.rule(), design, designs.listOwned(user));
        if (!result.passed()) {
            return new Completion(c.id(), false, false, 0, result.reason());
        }
        boolean created = award(user, c.xpReward(), "Challenge: " + c.title(), "CHALLENGE", c.id(), key);
        return new Completion(c.id(), true, !created, created ? c.xpReward() : 0, result.reason());
    }

    public Profile profile(UUID user) {
        int xp = jdbc.sql("SELECT coalesce(sum(amount), 0) FROM xp_transactions WHERE user_id = ?").param(user)
                .query(Integer.class).single();
        Set<String> done = Set.copyOf(jdbc.sql("SELECT source_id FROM xp_transactions WHERE user_id = ? AND source_type = 'CHALLENGE'")
                .param(user).query(String.class).list());
        int designCount = designs.listOwned(user).size();
        int level = levelFor(xp);
        int next = level + 1 < LEVEL_XP.length ? LEVEL_XP[level + 1] : LEVEL_XP[level];
        double progress = level + 1 < LEVEL_XP.length
                ? (double) (xp - LEVEL_XP[level]) / (LEVEL_XP[level + 1] - LEVEL_XP[level]) : 1.0;
        List<Badge> badges = List.of(
                new Badge("FIRST_DESIGN", "First Stitch", "Save your first design", designCount >= 1),
                new Badge("COLLECTOR", "Collector", "Save five designs", designCount >= 5),
                new Badge("CHALLENGER", "Challenger", "Complete a challenge", !done.isEmpty()),
                new Badge("TRENDSETTER", "Trendsetter", "Complete three challenges", done.size() >= 3));
        List<ChallengeStatus> statuses = challenges().stream()
                .map(c -> new ChallengeStatus(c.id(), c.title(), c.description(), c.xpReward(), done.contains(c.id()))).toList();
        List<LedgerEntry> recent = jdbc.sql("SELECT amount, reason, created_at FROM xp_transactions WHERE user_id = ? ORDER BY created_at DESC LIMIT 10")
                .param(user).query((rs, i) -> new LedgerEntry(rs.getInt("amount"), rs.getString("reason"),
                        rs.getTimestamp("created_at").toInstant())).list();
        return new Profile(xp, level + 1, LEVEL_NAMES[level], next, Math.min(1.0, progress), badges, statuses, recent);
    }

    static int levelFor(int xp) {
        int level = 0;
        for (int i = 0; i < LEVEL_XP.length; i++) {
            if (xp >= LEVEL_XP[i]) {
                level = i;
            }
        }
        return level;
    }

    private boolean claimed(UUID user, String key) {
        return jdbc.sql("SELECT count(*) FROM xp_transactions WHERE user_id = ? AND idempotency_key = ?")
                .params(user, key).query(Integer.class).single() > 0;
    }
}
