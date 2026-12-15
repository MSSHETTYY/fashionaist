package ai.fashionaist.design;

import ai.fashionaist.catalogue.Product;
import ai.fashionaist.catalogue.ProductRepository;
import ai.fashionaist.shared.AiClient;
import ai.fashionaist.shared.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/designs")
public class DesignController {

    private final DesignService designs;
    private final PriceEstimator prices;
    private final ProductRepository products;
    private final AiClient ai;
    private final DesignPromptService promptEdits;

    public DesignController(DesignService designs, PriceEstimator prices, ProductRepository products, AiClient ai,
                            DesignPromptService promptEdits) {
        this.designs = designs;
        this.prices = prices;
        this.products = products;
        this.ai = ai;
        this.promptEdits = promptEdits;
    }

    public record SaveDesign(@Size(max = 120) String name, @NotNull @Valid DesignSpec spec, @Size(max = 5) List<String> tags) {
    }

    @GetMapping
    public List<Design> list(@AuthenticationPrincipal Jwt jwt) {
        return designs.list(CurrentUser.of(jwt).id());
    }

    @PostMapping
    public ResponseEntity<Design> create(@Valid @RequestBody SaveDesign body, @AuthenticationPrincipal Jwt jwt) {
        Design d = designs.create(CurrentUser.of(jwt).id(), body.name(), body.spec(), body.tags(), null);
        return ResponseEntity.status(HttpStatus.CREATED).eTag(etag(d)).body(d);
    }

    @GetMapping("/{id}")
    public ResponseEntity<Design> get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        Design d = designs.get(CurrentUser.of(jwt).id(), id);
        return ResponseEntity.ok().eTag(etag(d)).body(d);
    }

    /** Saves a new version. If-Match carries the version the client edited (optimistic lock). */
    @PutMapping("/{id}")
    public ResponseEntity<Design> update(@PathVariable UUID id, @RequestHeader(name = "If-Match", required = false) String ifMatch,
                                         @Valid @RequestBody SaveDesign body, @AuthenticationPrincipal Jwt jwt) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new ResponseStatusException(HttpStatus.PRECONDITION_REQUIRED, "Send If-Match with the version you edited");
        }
        int expected;
        try {
            expected = Integer.parseInt(ifMatch.replace("W/", "").replace("\"", "").trim());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "If-Match must be a design version");
        }
        Design d = designs.update(CurrentUser.of(jwt).id(), id, expected, body.name(), body.spec(), body.tags());
        return ResponseEntity.ok().eTag(etag(d)).body(d);
    }

    @PostMapping("/{id}/duplicate")
    @ResponseStatus(HttpStatus.CREATED)
    public Design duplicate(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return designs.duplicate(CurrentUser.of(jwt).id(), id);
    }

    @GetMapping("/{id}/versions")
    public List<DesignRepository.VersionInfo> versions(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return designs.versions(CurrentUser.of(jwt).id(), id);
    }

    @GetMapping("/{id}/versions/{version}")
    public DesignSpec version(@PathVariable UUID id, @PathVariable int version, @AuthenticationPrincipal Jwt jwt) {
        return designs.specAt(CurrentUser.of(jwt).id(), id, version);
    }

    public record PromptEdit(@jakarta.validation.constraints.NotBlank @Size(max = 300) String prompt,
                             @NotNull @Valid DesignSpec spec, @Size(max = 7) List<String> tags) {
    }

    /** Plain-English edit of the Playground's current (unsaved) design. Returns the edited spec; nothing is saved. */
    @PostMapping("/prompt")
    public DesignPromptService.Result prompt(@Valid @RequestBody PromptEdit body) {
        return promptEdits.apply(body.prompt().trim(), body.spec(), body.tags());
    }

    public record EstimateRequest(@NotNull @Valid DesignSpec spec) {
    }

    public record Estimate(BigDecimal estimatedPrice, String currency, String label, String description) {
    }

    /** Live estimate for the Playground, without saving. Always labelled an estimate, never a quote. */
    @PostMapping("/estimate")
    public Estimate estimate(@Valid @RequestBody EstimateRequest body) {
        return new Estimate(prices.estimateInr(body.spec()), "INR", "Estimate", DesignText.describe(body.spec()));
    }

    /** "Shop the closest match": the design as a sentence, embedded, nearest real products of that garment. */
    @GetMapping("/{id}/closest-match")
    public List<Product.Scored> closestMatch(@PathVariable UUID id, @RequestParam(defaultValue = "4") int limit,
                                             @AuthenticationPrincipal Jwt jwt) {
        Design d = designs.get(CurrentUser.of(jwt).id(), id);
        return products.nearest(ai.embedQuery(DesignText.describe(d.spec())), List.of(d.spec().garment().name()),
                Math.clamp(limit, 1, 12));
    }

    private static String etag(Design d) {
        return "\"" + d.version() + "\"";
    }
}
