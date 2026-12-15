package ai.fashionaist.catalogue;

import ai.fashionaist.shared.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/**
 * Catalogue CRUD for retailers. The tenant always comes from the token, so a retailer can only
 * see and change their own products; anything else is a 404. (/api/v1/retailer/** needs RETAILER.)
 */
@RestController
@RequestMapping("/api/v1/retailer/products")
public class RetailerCatalogueController {

    private final ProductRepository products;

    public RetailerCatalogueController(ProductRepository products) {
        this.products = products;
    }

    @GetMapping
    public List<Product> list(@AuthenticationPrincipal Jwt jwt) {
        return products.listForTenant(CurrentUser.of(jwt).requireTenant());
    }

    @GetMapping("/{id}")
    public Product get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return products.findForTenant(id, CurrentUser.of(jwt).requireTenant()).orElseThrow(RetailerCatalogueController::notFound);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Product create(@Valid @RequestBody ProductInput in, @AuthenticationPrincipal Jwt jwt) {
        UUID tenant = CurrentUser.of(jwt).requireTenant();
        try {
            UUID id = products.insert(tenant, in);
            return products.findForTenant(id, tenant).orElseThrow();
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SKU already exists: " + in.sku());
        }
    }

    @PutMapping("/{id}")
    public Product update(@PathVariable UUID id, @Valid @RequestBody ProductInput in, @AuthenticationPrincipal Jwt jwt) {
        UUID tenant = CurrentUser.of(jwt).requireTenant();
        try {
            if (!products.update(id, tenant, in)) {
                throw notFound();
            }
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SKU already exists: " + in.sku());
        }
        return products.findForTenant(id, tenant).orElseThrow();
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivate(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        if (!products.deactivate(id, CurrentUser.of(jwt).requireTenant())) {
            throw notFound();
        }
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
    }
}
