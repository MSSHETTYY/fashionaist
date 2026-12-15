package ai.fashionaist.assistant;

import ai.fashionaist.shared.Vectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Repository
public class KnowledgeRepository {

    public record Hit(UUID id, String source, String heading, String content, double similarity) {
    }

    private final JdbcClient jdbc;

    public KnowledgeRepository(JdbcTemplate jdbcTemplate) {
        this.jdbc = JdbcClient.create(jdbcTemplate);
    }

    public List<Hit> nearest(float[] vector, int limit) {
        String v = Vectors.literal(vector);
        return jdbc.sql("""
                        SELECT id, source, heading, content, 1 - (embedding <=> CAST(? AS vector)) AS similarity
                        FROM knowledge_chunks ORDER BY embedding <=> CAST(? AS vector) LIMIT ?""")
                .params(v, v, limit)
                .query((rs, i) -> new Hit(rs.getObject("id", UUID.class), rs.getString("source"),
                        rs.getString("heading"), rs.getString("content"), rs.getDouble("similarity")))
                .list();
    }

    /** Hashes already embedded with the given model; anything else must be (re-)embedded. */
    public Set<String> shasForModel(String model) {
        return Set.copyOf(jdbc.sql("SELECT content_sha FROM knowledge_chunks WHERE embed_model = ?")
                .param(model).query(String.class).list());
    }

    /** Removes chunks that no longer exist in the sources or were embedded by another model. */
    public int deleteStale(Collection<String> keepShas, String model) {
        return jdbc.sql("DELETE FROM knowledge_chunks WHERE embed_model <> ? OR NOT (content_sha = ANY(?))")
                .params(model, keepShas.toArray(String[]::new)).update();
    }

    public void insert(KnowledgeChunker.Chunk chunk, float[] vector, String model) {
        jdbc.sql("""
                        INSERT INTO knowledge_chunks (source, heading, content, content_sha, embedding, embed_model)
                        VALUES (?, ?, ?, ?, CAST(? AS vector), ?)
                        ON CONFLICT (content_sha) DO UPDATE
                        SET embedding = EXCLUDED.embedding, embed_model = EXCLUDED.embed_model, updated_at = now()""")
                .params(chunk.source(), chunk.heading(), chunk.content(), chunk.sha(), Vectors.literal(vector), model)
                .update();
    }

    public long count() {
        return jdbc.sql("SELECT count(*) FROM knowledge_chunks").query(Long.class).single();
    }
}
