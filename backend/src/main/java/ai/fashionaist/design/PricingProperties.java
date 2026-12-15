package ai.fashionaist.design;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.Map;

/** Price table from application.yml, so prices change without a code change. */
@ConfigurationProperties(prefix = "fashionaist.pricing")
public record PricingProperties(
        Map<DesignSpec.Garment, BigDecimal> base,
        Map<DesignSpec.Fabric, BigDecimal> fabricMultiplier,
        Map<DesignSpec.EmbellishmentType, BigDecimal> embellishment
) {
}
