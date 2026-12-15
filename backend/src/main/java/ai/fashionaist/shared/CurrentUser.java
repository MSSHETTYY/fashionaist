package ai.fashionaist.shared;

import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/** The caller, read from the verified JWT. Never from the request body. */
public record CurrentUser(UUID id, UUID tenantId, List<String> roles) {

    public static CurrentUser of(Jwt jwt) {
        String tenant = jwt.getClaimAsString("tenantId");
        List<String> roles = jwt.getClaimAsStringList("roles");
        return new CurrentUser(UUID.fromString(jwt.getSubject()),
                tenant == null ? null : UUID.fromString(tenant),
                roles == null ? List.of() : roles);
    }

    public boolean isRetailer() {
        return roles.contains("RETAILER");
    }

    /** Tenant of a retailer; a retailer token without one is a configuration error, not a user error. */
    public UUID requireTenant() {
        if (tenantId == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No retailer tenant on this account");
        }
        return tenantId;
    }
}
