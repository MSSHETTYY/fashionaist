package ai.fashionaist.imaging;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ImageAnalysisRepository {

    public record Image(UUID id, UUID ownerId, String storageKey, String contentType, int sizeBytes, String sha256,
                        Instant createdAt) {
    }

    public record Job(UUID id, UUID ownerId, UUID imageId, String sha256, String status, String provider,
                      Boolean simulated, Map<String, Object> result, String error, Instant createdAt) {
    }

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final RowMapper<Job> jobRow;

    public ImageAnalysisRepository(JdbcTemplate jdbcTemplate, ObjectMapper json) {
        this.jdbc = JdbcClient.create(jdbcTemplate);
        this.json = json;
        this.jobRow = (rs, i) -> {
            String result = rs.getString("result");
            return new Job(rs.getObject("id", UUID.class), rs.getObject("owner_id", UUID.class),
                    rs.getObject("image_id", UUID.class), rs.getString("image_sha256"), rs.getString("status"),
                    rs.getString("provider"), (Boolean) rs.getObject("is_simulated"),
                    result == null ? null : json.readValue(result, MAP), rs.getString("error"),
                    rs.getTimestamp("created_at").toInstant());
        };
    }

    public UUID insertImage(UUID owner, String key, String contentType, int size, String sha) {
        return jdbc.sql("INSERT INTO images (owner_id, storage_key, content_type, size_bytes, sha256) VALUES (?, ?, ?, ?, ?) RETURNING id")
                .params(owner, key, contentType, size, sha).query(UUID.class).single();
    }

    public Optional<Image> findImage(UUID id) {
        return jdbc.sql("SELECT * FROM images WHERE id = ?").param(id)
                .query((rs, i) -> new Image(rs.getObject("id", UUID.class), rs.getObject("owner_id", UUID.class),
                        rs.getString("storage_key"), rs.getString("content_type"), rs.getInt("size_bytes"),
                        rs.getString("sha256"), rs.getTimestamp("created_at").toInstant()))
                .optional();
    }

    public List<Image> imagesOlderThan(Instant cutoff) {
        return jdbc.sql("SELECT * FROM images WHERE created_at < ?").param(java.sql.Timestamp.from(cutoff))
                .query((rs, i) -> new Image(rs.getObject("id", UUID.class), rs.getObject("owner_id", UUID.class),
                        rs.getString("storage_key"), rs.getString("content_type"), rs.getInt("size_bytes"),
                        rs.getString("sha256"), rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    public void deleteImage(UUID id) {
        jdbc.sql("DELETE FROM images WHERE id = ?").param(id).update();
    }

    public UUID insertJob(UUID owner, UUID imageId, String sha) {
        return jdbc.sql("INSERT INTO image_analysis_jobs (owner_id, image_id, image_sha256, status) VALUES (?, ?, ?, 'PENDING') RETURNING id")
                .params(owner, imageId, sha).query(UUID.class).single();
    }

    /** A cache hit: the same photo was analysed before, so the new job starts DONE with that result. */
    public UUID insertCachedJob(UUID owner, UUID imageId, Job cached) {
        return jdbc.sql("""
                        INSERT INTO image_analysis_jobs (owner_id, image_id, image_sha256, status, provider, is_simulated, result)
                        VALUES (?, ?, ?, 'DONE', ?, ?, CAST(? AS jsonb)) RETURNING id""")
                .params(owner, imageId, cached.sha256(), cached.provider(), cached.simulated(), json.writeValueAsString(cached.result()))
                .query(UUID.class).single();
    }

    public Optional<Job> latestDoneForSha(String sha) {
        return jdbc.sql("SELECT * FROM image_analysis_jobs WHERE image_sha256 = ? AND status = 'DONE' ORDER BY created_at DESC LIMIT 1")
                .param(sha).query(jobRow).optional();
    }

    public Optional<Job> findJob(UUID id) {
        return jdbc.sql("SELECT * FROM image_analysis_jobs WHERE id = ?").param(id).query(jobRow).optional();
    }

    public Optional<Job> findOwnedJob(UUID id, UUID owner) {
        return jdbc.sql("SELECT * FROM image_analysis_jobs WHERE id = ? AND owner_id = ?").params(id, owner).query(jobRow).optional();
    }

    public void markRunning(UUID id) {
        jdbc.sql("UPDATE image_analysis_jobs SET status = 'RUNNING', updated_at = now() WHERE id = ?").param(id).update();
    }

    public void markDone(UUID id, String provider, boolean simulated, Map<String, Object> result) {
        jdbc.sql("""
                        UPDATE image_analysis_jobs SET status = 'DONE', provider = ?, is_simulated = ?, result = CAST(? AS jsonb),
                               error = NULL, updated_at = now() WHERE id = ?""")
                .params(provider, simulated, json.writeValueAsString(result), id).update();
    }

    public void markFailed(UUID id, String error) {
        jdbc.sql("UPDATE image_analysis_jobs SET status = 'FAILED', error = ?, updated_at = now() WHERE id = ?")
                .params(error, id).update();
    }
}
