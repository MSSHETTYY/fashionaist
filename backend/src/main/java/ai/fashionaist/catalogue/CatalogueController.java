package ai.fashionaist.catalogue;

import ai.fashionaist.analytics.AnalyticsService;
import ai.fashionaist.shared.AiClient;
import ai.fashionaist.shared.Colours;
import ai.fashionaist.shared.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.*;

/** Discover: browse, filter, keyword search, natural-language search, semantic and similar products. */
@RestController
@RequestMapping("/api/v1")
public class CatalogueController {

    private final ProductRepository products;
    private final AiClient ai;
    private final AnalyticsService analytics;

    public CatalogueController(ProductRepository products, AiClient ai, AnalyticsService analytics) {
        this.products = products;
        this.ai = ai;
        this.analytics = analytics;
    }

    @GetMapping("/products")
    public ProductRepository.Page list(@RequestParam(required = false) String category,
                                       @RequestParam(required = false) String garment,
                                       @RequestParam(required = false) String colour,
                                       @RequestParam(required = false) String occasion,
                                       @RequestParam(required = false) String fabric,
                                       @RequestParam(required = false) String silhouette,
                                       @RequestParam(required = false) BigDecimal priceMin,
                                       @RequestParam(required = false) BigDecimal priceMax,
                                       @RequestParam(required = false) String q,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "24") int size) {
        var filters = new ProductRepository.Filters(category, garment, colour, occasion, fabric, silhouette,
                priceMin, priceMax, q, null);
        return products.search(filters, Math.max(0, page), Math.clamp(size, 1, 60));
    }

    @GetMapping("/products/{id}")
    public Product get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        Product p = products.findActive(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        analytics.record("PRODUCT_VIEWED", CurrentUser.of(jwt).id(), p.tenantId(),
                Map.of("productId", p.id().toString(), "category", p.category()));
        return p;
    }

    @GetMapping("/products/{id}/similar")
    public List<Product.Scored> similar(@PathVariable UUID id, @RequestParam(defaultValue = "6") int limit) {
        products.findActive(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return products.similar(id, Math.clamp(limit, 1, 20));
    }

    public record NaturalQuery(@NotBlank @Size(max = 300) String query) {
    }

    /** {@code relaxedColour} is set when no product had the exact colour and the colour family was used instead. */
    public record NaturalResult(Map<String, Object> filters, String parser, boolean simulated,
                                List<Product> products, List<Product.Scored> semantic, String relaxedColour) {
    }

    /**
     * "sage green lehenga for a sangeet under 8000" → structured filters (parsed by the AI service)
     * plus semantic neighbours, so a query that over-filters to zero results still finds something.
     */
    @PostMapping("/search/natural")
    public NaturalResult natural(@Valid @RequestBody NaturalQuery body, @AuthenticationPrincipal Jwt jwt) {
        AiClient.ParsedSearch parsed = ai.parseSearch(body.query());
        Map<String, Object> f = parsed.filters() == null ? Map.of() : parsed.filters();
        var filters = new ProductRepository.Filters(str(f.get("category")), null, str(f.get("colour")),
                str(f.get("occasion")), str(f.get("fabric")), str(f.get("silhouette")), null,
                num(f.get("priceMax")), str(f.get("q")), null);
        List<Product> exact = products.search(filters, 0, 24).items();
        String relaxed = null;
        if (exact.isEmpty() && filters.colour() != null) {
            // No exact colour match: fall back to the colour family, and say so (emerald -> greens such as teal).
            Map<UUID, Product> family = new LinkedHashMap<>();
            for (String shade : Colours.sameFamily(filters.colour())) {
                var f2 = new ProductRepository.Filters(filters.category(), null, shade, filters.occasion(), filters.fabric(),
                        filters.silhouette(), null, filters.priceMax(), filters.q(), null);
                products.search(f2, 0, 24).items().forEach(p -> family.putIfAbsent(p.id(), p));
            }
            if (!family.isEmpty()) {
                exact = List.copyOf(family.values());
                relaxed = Colours.family(filters.colour()).split(" ")[0];
            }
        }
        List<Product.Scored> semantic = products.nearest(ai.embedQuery(body.query()), categories(f), 8);
        analytics.record("SEARCH", CurrentUser.of(jwt).id(), null, Map.of("query", body.query(), "hits", exact.size()));
        return new NaturalResult(f, parsed.provider(), parsed.simulated(), exact, semantic, relaxed);
    }

    public record SemanticQuery(@NotBlank @Size(max = 500) String query, List<String> categories,
                                Integer limit) {
    }

    @PostMapping("/search/semantic")
    public List<Product.Scored> semantic(@Valid @RequestBody SemanticQuery body) {
        int limit = body.limit() == null ? 8 : Math.clamp(body.limit(), 1, 24);
        return products.nearest(ai.embedQuery(body.query()), body.categories(), limit);
    }

    private static List<String> categories(Map<String, Object> f) {
        String c = str(f.get("category"));
        return c == null ? List.of() : List.of(c.toUpperCase());
    }

    private static String str(Object o) {
        return o == null || o.toString().isBlank() ? null : o.toString();
    }

    private static BigDecimal num(Object o) {
        if (o == null) {
            return null;
        }
        try {
            return new BigDecimal(o.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
