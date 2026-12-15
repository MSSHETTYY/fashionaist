package ai.fashionaist.catalogue;

import ai.fashionaist.shared.Vectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Plain SQL over JdbcClient: the queries use pgvector operators and dynamic filters, which are
 * clearer as SQL than as JPA criteria. {@code <=>} is cosine distance, so similarity = 1 − distance.
 */
@Repository
public class ProductRepository {

    private static final String COLUMNS = """
            p.id, p.tenant_id, t.name AS tenant_name, p.sku, p.name, p.description, p.category, p.garment,
            p.silhouette, p.fabric, p.colour_name, p.colour_hex, p.occasion, p.price_inr, p.active, p.image_url""";
    private static final String FROM = " FROM products p JOIN tenants t ON t.id = p.tenant_id ";

    static final RowMapper<Product> ROW = (rs, i) -> new Product(
            rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class), rs.getString("tenant_name"),
            rs.getString("sku"), rs.getString("name"), rs.getString("description"), rs.getString("category"),
            rs.getString("garment"), rs.getString("silhouette"), rs.getString("fabric"),
            rs.getString("colour_name"), rs.getString("colour_hex"), rs.getString("occasion"),
            rs.getBigDecimal("price_inr"), rs.getBoolean("active"), rs.getString("image_url"));

    private final JdbcClient jdbc;

    public ProductRepository(JdbcTemplate jdbcTemplate) {
        this.jdbc = JdbcClient.create(jdbcTemplate);
    }

    public record Filters(String category, String garment, String colour, String occasion, String fabric,
                          String silhouette, BigDecimal priceMin, BigDecimal priceMax, String q, UUID tenantId) {

        public static Filters none() {
            return new Filters(null, null, null, null, null, null, null, null, null, null);
        }
    }

    public record Page(List<Product> items, long total, int page, int size) {
    }

    public Page search(Filters f, int page, int size) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE p.active");
        eq(where, args, "p.category", upper(f.category()));
        eq(where, args, "p.garment", upper(f.garment()));
        eq(where, args, "p.occasion", upper(f.occasion()));
        eq(where, args, "p.fabric", upper(f.fabric()));
        eq(where, args, "p.silhouette", upper(f.silhouette()));
        if (f.tenantId() != null) {
            where.append(" AND p.tenant_id = ?");
            args.add(f.tenantId());
        }
        if (f.colour() != null && !f.colour().isBlank()) {
            where.append(" AND p.colour_name ILIKE ?");
            args.add("%" + f.colour().trim() + "%");
        }
        if (f.priceMin() != null) {
            where.append(" AND p.price_inr >= ?");
            args.add(f.priceMin());
        }
        if (f.priceMax() != null) {
            where.append(" AND p.price_inr <= ?");
            args.add(f.priceMax());
        }
        if (f.q() != null && !f.q().isBlank()) {
            where.append(" AND (p.name ILIKE ? OR p.description ILIKE ? OR p.colour_name ILIKE ?)");
            String like = "%" + f.q().trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
        }
        long total = jdbc.sql("SELECT count(*)" + FROM + where).params(args).query(Long.class).single();
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((long) page * size);
        // Garments first (the hero of the catalogue), then accessories.
        List<Product> items = jdbc.sql("SELECT " + COLUMNS + FROM + where
                        + " ORDER BY CASE p.category WHEN 'GOWN' THEN 0 WHEN 'LEHENGA' THEN 1 ELSE 2 END, p.category, p.price_inr DESC, p.name"
                        + " LIMIT ? OFFSET ?")
                .params(pageArgs).query(ROW).list();
        return new Page(items, total, page, size);
    }

    public Optional<Product> findActive(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + FROM + " WHERE p.id = ? AND p.active").param(id).query(ROW).optional();
    }

    public List<Product> findActiveByIds(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT " + COLUMNS + FROM + " WHERE p.active AND p.id = ANY(?)")
                .param(ids.toArray(UUID[]::new)).query(ROW).list();
    }

    /** Nearest products to another product, same category, by embedding. */
    public List<Product.Scored> similar(UUID id, int limit) {
        return jdbc.sql("SELECT " + COLUMNS + ", 1 - (p.embedding <=> s.embedding) AS similarity" + FROM
                        + " JOIN products s ON s.id = ? WHERE p.active AND p.id <> s.id AND p.category = s.category"
                        + " AND p.embedding IS NOT NULL AND s.embedding IS NOT NULL"
                        + " ORDER BY p.embedding <=> s.embedding LIMIT ?")
                .params(id, limit).query(SCORED).list();
    }

    /** Nearest products to a query vector, optionally restricted to categories. */
    public List<Product.Scored> nearest(float[] vector, Collection<String> categories, int limit) {
        List<Object> args = new ArrayList<>();
        args.add(Vectors.literal(vector));
        StringBuilder sql = new StringBuilder("SELECT " + COLUMNS + ", 1 - (p.embedding <=> CAST(? AS vector)) AS similarity"
                + FROM + " WHERE p.active AND p.embedding IS NOT NULL");
        if (categories != null && !categories.isEmpty()) {
            sql.append(" AND p.category = ANY(?)");
            args.add(categories.toArray(String[]::new));
        }
        sql.append(" ORDER BY p.embedding <=> CAST(? AS vector) LIMIT ?");
        args.add(Vectors.literal(vector));
        args.add(limit);
        return jdbc.sql(sql.toString()).params(args).query(SCORED).list();
    }

    // --- retailer (tenant-scoped) -----------------------------------------------------------

    public List<Product> listForTenant(UUID tenantId) {
        return jdbc.sql("SELECT " + COLUMNS + FROM + " WHERE p.tenant_id = ? ORDER BY p.active DESC, p.category, p.name")
                .param(tenantId).query(ROW).list();
    }

    /** Scoped by tenant: another tenant's product is simply not found (404, not 403). */
    public Optional<Product> findForTenant(UUID id, UUID tenantId) {
        return jdbc.sql("SELECT " + COLUMNS + FROM + " WHERE p.id = ? AND p.tenant_id = ?")
                .params(id, tenantId).query(ROW).optional();
    }

    public UUID insert(UUID tenantId, ProductInput in) {
        return jdbc.sql("""
                        INSERT INTO products (tenant_id, sku, name, description, category, garment, silhouette, fabric,
                                              colour_name, colour_hex, occasion, price_inr, image_url)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id""")
                .params(tenantId, in.sku(), in.name(), in.description(), in.category(), in.garment(), in.silhouette(),
                        in.fabric(), in.colourName(), in.colourHex().toUpperCase(), in.occasion(), in.priceInr(), in.imageUrl())
                .query(UUID.class).single();
    }

    /** Clears the embedding so the indexer re-embeds the changed text. */
    public boolean update(UUID id, UUID tenantId, ProductInput in) {
        return jdbc.sql("""
                        UPDATE products SET sku = ?, name = ?, description = ?, category = ?, garment = ?, silhouette = ?,
                               fabric = ?, colour_name = ?, colour_hex = ?, occasion = ?, price_inr = ?, image_url = ?,
                               active = true, embedding = NULL, embed_model = NULL, updated_at = now()
                        WHERE id = ? AND tenant_id = ?""")
                .params(in.sku(), in.name(), in.description(), in.category(), in.garment(), in.silhouette(), in.fabric(),
                        in.colourName(), in.colourHex().toUpperCase(), in.occasion(), in.priceInr(), in.imageUrl(), id, tenantId)
                .update() == 1;
    }

    public boolean deactivate(UUID id, UUID tenantId) {
        return jdbc.sql("UPDATE products SET active = false, updated_at = now() WHERE id = ? AND tenant_id = ?")
                .params(id, tenantId).update() == 1;
    }

    public long countForTenant(UUID tenantId) {
        return jdbc.sql("SELECT count(*) FROM products WHERE tenant_id = ? AND active").param(tenantId)
                .query(Long.class).single();
    }

    public long countAll() {
        return jdbc.sql("SELECT count(*) FROM products").query(Long.class).single();
    }

    // --- embedding index --------------------------------------------------------------------

    public List<Product> needingEmbedding(String model, int limit) {
        return jdbc.sql("SELECT " + COLUMNS + FROM + " WHERE p.embedding IS NULL OR p.embed_model IS DISTINCT FROM ? LIMIT ?")
                .params(model, limit).query(ROW).list();
    }

    public void saveEmbedding(UUID id, float[] vector, String model) {
        jdbc.sql("UPDATE products SET embedding = CAST(? AS vector), embed_model = ? WHERE id = ?")
                .params(Vectors.literal(vector), model, id).update();
    }

    private static final RowMapper<Product.Scored> SCORED = (rs, i) ->
            new Product.Scored(ROW.mapRow(rs, i), rs.getDouble("similarity"));

    private static void eq(StringBuilder where, List<Object> args, String column, String value) {
        if (value != null && !value.isBlank()) {
            where.append(" AND ").append(column).append(" = ?");
            args.add(value);
        }
    }

    private static String upper(String s) {
        return s == null ? null : s.trim().toUpperCase();
    }
}
