package ai.fashionaist.orders;

import ai.fashionaist.analytics.AnalyticsService;
import ai.fashionaist.design.Design;
import ai.fashionaist.design.DesignService;
import ai.fashionaist.design.DesignText;
import ai.fashionaist.shared.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class OrderService {

    public record Order(UUID id, UUID customerId, UUID tenantId, String tenantName, UUID designId, String designName,
                        int designVersion, OrderStatus status, BigDecimal estimatedPrice, String note,
                        String designSummary, List<OrderStatus> nextStatuses, Instant createdAt, Instant updatedAt) {
    }

    private static final String SELECT = """
            SELECT o.*, t.name AS tenant_name, d.name AS design_name FROM orders o
            JOIN tenants t ON t.id = o.tenant_id JOIN designs d ON d.id = o.design_id""";

    private final JdbcClient jdbc;
    private final DesignService designs;
    private final AnalyticsService analytics;
    private final RowMapper<Order> row;

    public OrderService(JdbcTemplate jdbcTemplate, DesignService designs, AnalyticsService analytics,
                        ai.fashionaist.design.DesignRepository designRepo) {
        this.jdbc = JdbcClient.create(jdbcTemplate);
        this.designs = designs;
        this.analytics = analytics;
        this.row = (rs, i) -> {
            OrderStatus status = OrderStatus.valueOf(rs.getString("status"));
            UUID designId = rs.getObject("design_id", UUID.class);
            int version = rs.getInt("design_version");
            String summary = designRepo.specAt(designId, version).map(DesignText::describe).orElse(null);
            return new Order(rs.getObject("id", UUID.class), rs.getObject("customer_id", UUID.class),
                    rs.getObject("tenant_id", UUID.class), rs.getString("tenant_name"), designId, rs.getString("design_name"),
                    version, status, rs.getBigDecimal("estimated_price"), rs.getString("note"), summary,
                    List.copyOf(status.retailerNext()), rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant());
        };
    }

    /**
     * Submit a design for a quote. The Idempotency-Key makes a retried submit return the original
     * order instead of creating a second one.
     */
    @Transactional
    public Order submit(CurrentUser user, UUID designId, UUID tenantId, String note, String idempotencyKey) {
        Optional<Order> existing = jdbc.sql(SELECT + " WHERE o.customer_id = ? AND o.idempotency_key = ?")
                .params(user.id(), idempotencyKey).query(row).optional();
        if (existing.isPresent()) {
            return existing.get();
        }
        Design design = designs.get(user.id(), designId);
        Integer tenantExists = jdbc.sql("SELECT count(*) FROM tenants WHERE id = ?").param(tenantId).query(Integer.class).single();
        if (tenantExists == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Retailer not found");
        }
        UUID id = jdbc.sql("""
                        INSERT INTO orders (customer_id, tenant_id, design_id, design_version, status, estimated_price, note, idempotency_key)
                        VALUES (?, ?, ?, ?, 'SUBMITTED', ?, ?, ?)
                        ON CONFLICT (customer_id, idempotency_key) DO NOTHING RETURNING id""")
                .params(user.id(), tenantId, design.id(), design.version(), design.estimatedPrice(), note, idempotencyKey)
                .query(UUID.class).optional()
                .orElse(null);
        if (id == null) { // a concurrent duplicate won the race
            return jdbc.sql(SELECT + " WHERE o.customer_id = ? AND o.idempotency_key = ?").params(user.id(), idempotencyKey)
                    .query(row).single();
        }
        history(id, null, OrderStatus.SUBMITTED, user.id());
        analytics.record("ORDER_SUBMITTED", user.id(), tenantId, Map.of("orderId", id.toString(), "designId", design.id().toString()));
        return find(id).orElseThrow();
    }

    public List<Order> forCustomer(UUID customer) {
        return jdbc.sql(SELECT + " WHERE o.customer_id = ? ORDER BY o.created_at DESC").param(customer).query(row).list();
    }

    public List<Order> forTenant(UUID tenant) {
        return jdbc.sql(SELECT + " WHERE o.tenant_id = ? ORDER BY o.created_at DESC").param(tenant).query(row).list();
    }

    /** Retailers move their own tenant's orders; customers may only cancel their own. Illegal moves are 409. */
    @Transactional
    public Order changeStatus(CurrentUser user, UUID orderId, OrderStatus next) {
        Order order = (user.isRetailer()
                ? jdbc.sql(SELECT + " WHERE o.id = ? AND o.tenant_id = ? FOR UPDATE OF o").params(orderId, user.requireTenant())
                : jdbc.sql(SELECT + " WHERE o.id = ? AND o.customer_id = ? FOR UPDATE OF o").params(orderId, user.id()))
                .query(row).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        boolean allowed = user.isRetailer() ? order.status().retailerCanMoveTo(next) : order.status().customerCanMoveTo(next);
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot move an order from " + order.status() + " to " + next);
        }
        jdbc.sql("UPDATE orders SET status = ?, updated_at = now() WHERE id = ?").params(next.name(), orderId).update();
        history(orderId, order.status(), next, user.id());
        return find(orderId).orElseThrow();
    }

    public record HistoryEntry(OrderStatus from, OrderStatus to, Instant at) {
    }

    public List<HistoryEntry> history(CurrentUser user, UUID orderId) {
        String scope = user.isRetailer() ? "tenant_id" : "customer_id";
        UUID scopeId = user.isRetailer() ? user.requireTenant() : user.id();
        Integer visible = jdbc.sql("SELECT count(*) FROM orders WHERE id = ? AND " + scope + " = ?").params(orderId, scopeId)
                .query(Integer.class).single();
        if (visible == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
        }
        return jdbc.sql("SELECT from_status, to_status, created_at FROM order_status_history WHERE order_id = ? ORDER BY created_at")
                .param(orderId).query((rs, i) -> new HistoryEntry(
                        rs.getString("from_status") == null ? null : OrderStatus.valueOf(rs.getString("from_status")),
                        OrderStatus.valueOf(rs.getString("to_status")), rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    public record Retailer(UUID id, String slug, String name) {
    }

    public List<Retailer> retailers() {
        return jdbc.sql("SELECT id, slug, name FROM tenants ORDER BY name")
                .query((rs, i) -> new Retailer(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"))).list();
    }

    private Optional<Order> find(UUID id) {
        return jdbc.sql(SELECT + " WHERE o.id = ?").param(id).query(row).optional();
    }

    private void history(UUID orderId, OrderStatus from, OrderStatus to, UUID by) {
        jdbc.sql("INSERT INTO order_status_history (order_id, from_status, to_status, changed_by) VALUES (?, ?, ?, ?)")
                .params(orderId, from == null ? null : from.name(), to.name(), by).update();
    }
}
