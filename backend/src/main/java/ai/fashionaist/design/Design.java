package ai.fashionaist.design;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record Design(
        UUID id,
        UUID ownerId,
        String name,
        UUID parentDesignId,
        int version,
        List<String> tags,
        BigDecimal estimatedPrice,
        DesignSpec spec,
        Instant createdAt,
        Instant updatedAt
) {

    /** Published after a design version is saved; analytics and gamification listen. */
    public record Saved(Design design, boolean created) {
    }
}
