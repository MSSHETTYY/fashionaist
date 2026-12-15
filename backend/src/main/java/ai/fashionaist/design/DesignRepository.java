package ai.fashionaist.design;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Designs and their versions. The spec is JSONB, serialised with the app's Jackson mapper. */
@Repository
public class DesignRepository {

    private static final String SELECT = """
            SELECT d.id, d.owner_id, d.name, d.parent_design_id, d.current_version, d.tags, d.estimated_price,
                   v.spec::text AS spec, d.created_at, d.updated_at
            FROM designs d JOIN design_versions v ON v.design_id = d.id AND v.version = d.current_version""";

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final RowMapper<Design> row;

    public DesignRepository(JdbcTemplate jdbcTemplate, ObjectMapper json) {
        this.jdbc = JdbcClient.create(jdbcTemplate);
        this.json = json;
        this.row = (rs, i) -> new Design(
                rs.getObject("id", UUID.class), rs.getObject("owner_id", UUID.class), rs.getString("name"),
                rs.getObject("parent_design_id", UUID.class), rs.getInt("current_version"), tags(rs.getArray("tags")),
                rs.getBigDecimal("estimated_price"), json.readValue(rs.getString("spec"), DesignSpec.class),
                rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());
    }

    public Optional<Design> find(UUID id) {
        return jdbc.sql(SELECT + " WHERE d.id = ?").param(id).query(row).optional();
    }

    /** Owner-scoped: someone else's design is not found. */
    public Optional<Design> findOwned(UUID id, UUID ownerId) {
        return jdbc.sql(SELECT + " WHERE d.id = ? AND d.owner_id = ?").params(id, ownerId).query(row).optional();
    }

    public List<Design> listOwned(UUID ownerId) {
        return jdbc.sql(SELECT + " WHERE d.owner_id = ? ORDER BY d.updated_at DESC").param(ownerId).query(row).list();
    }

    public UUID insert(UUID ownerId, String name, UUID parentId, List<String> tags, BigDecimal price, DesignSpec spec) {
        UUID id = jdbc.sql("""
                        INSERT INTO designs (owner_id, name, parent_design_id, current_version, tags, estimated_price)
                        VALUES (?, ?, ?, 1, ?, ?) RETURNING id""")
                .params(ownerId, name, parentId, tags.toArray(String[]::new), price)
                .query(UUID.class).single();
        insertVersion(id, 1, spec);
        return id;
    }

    /**
     * Compare-and-set on current_version: only the writer that read version N can create N+1.
     * Returns false when someone else saved first (the caller answers 412).
     */
    public boolean update(UUID id, UUID ownerId, int expectedVersion, String name, List<String> tags,
                          BigDecimal price, DesignSpec spec) {
        int updated = jdbc.sql("""
                        UPDATE designs SET current_version = current_version + 1, name = ?, tags = ?, estimated_price = ?,
                               updated_at = now()
                        WHERE id = ? AND owner_id = ? AND current_version = ?""")
                .params(name, tags.toArray(String[]::new), price, id, ownerId, expectedVersion).update();
        if (updated == 0) {
            return false;
        }
        insertVersion(id, expectedVersion + 1, spec);
        return true;
    }

    public record VersionInfo(int version, Instant createdAt) {
    }

    public List<VersionInfo> versions(UUID id) {
        return jdbc.sql("SELECT version, created_at FROM design_versions WHERE design_id = ? ORDER BY version DESC")
                .param(id).query((rs, i) -> new VersionInfo(rs.getInt("version"), rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    public Optional<DesignSpec> specAt(UUID id, int version) {
        return jdbc.sql("SELECT spec::text FROM design_versions WHERE design_id = ? AND version = ?")
                .params(id, version).query(String.class).optional()
                .map(s -> json.readValue(s, DesignSpec.class));
    }

    private void insertVersion(UUID id, int version, DesignSpec spec) {
        jdbc.sql("INSERT INTO design_versions (design_id, version, spec) VALUES (?, ?, CAST(? AS jsonb))")
                .params(id, version, json.writeValueAsString(spec)).update();
    }

    private static List<String> tags(Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }
        return Arrays.stream((Object[]) array.getArray()).map(Object::toString).toList();
    }
}
