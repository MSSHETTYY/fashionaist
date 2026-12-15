package ai.fashionaist.orders;

import ai.fashionaist.shared.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class OrderController {

    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    public record SubmitOrder(@NotNull UUID designId, @NotNull UUID tenantId, @Size(max = 1000) String note) {
    }

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    public OrderService.Order submit(@RequestHeader(name = "Idempotency-Key", required = false) String key,
                                     @Valid @RequestBody SubmitOrder body, @AuthenticationPrincipal Jwt jwt) {
        if (key == null || key.isBlank() || key.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Send an Idempotency-Key header (max 100 characters)");
        }
        return orders.submit(CurrentUser.of(jwt), body.designId(), body.tenantId(), body.note(), key);
    }

    /** Customers see their orders; retailers see their tenant's. */
    @GetMapping("/orders")
    public List<OrderService.Order> list(@AuthenticationPrincipal Jwt jwt) {
        CurrentUser user = CurrentUser.of(jwt);
        return user.isRetailer() ? orders.forTenant(user.requireTenant()) : orders.forCustomer(user.id());
    }

    public record StatusChange(@NotNull OrderStatus status) {
    }

    @PatchMapping("/orders/{id}/status")
    public OrderService.Order status(@PathVariable UUID id, @Valid @RequestBody StatusChange body, @AuthenticationPrincipal Jwt jwt) {
        return orders.changeStatus(CurrentUser.of(jwt), id, body.status());
    }

    @GetMapping("/orders/{id}/history")
    public List<OrderService.HistoryEntry> history(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return orders.history(CurrentUser.of(jwt), id);
    }

    @GetMapping("/retailers")
    public List<OrderService.Retailer> retailers() {
        return orders.retailers();
    }
}
