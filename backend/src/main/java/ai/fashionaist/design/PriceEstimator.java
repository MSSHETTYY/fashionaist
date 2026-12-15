package ai.fashionaist.design;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Deterministic estimate: base(garment) x multiplier(fabric) + sum(embellishment add-ons),
 * rounded to the nearest 50 INR. Always shown to users as an "Estimate", never a quote.
 */
@Component
public class PriceEstimator {

    private static final BigDecimal ROUND_TO = BigDecimal.valueOf(50);

    private final PricingProperties table;

    public PriceEstimator(PricingProperties table) {
        this.table = table;
    }

    public BigDecimal estimateInr(DesignSpec spec) {
        BigDecimal base = required(table.base().get(spec.garment()), "base price", spec.garment());
        BigDecimal multiplier = required(table.fabricMultiplier().get(spec.fabric()), "fabric multiplier", spec.fabric());
        BigDecimal addOns = spec.embellishments().stream()
                .map(e -> required(table.embellishment().get(e.type()), "embellishment price", e.type()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal raw = base.multiply(multiplier).add(addOns);
        return raw.divide(ROUND_TO, 0, RoundingMode.HALF_UP).multiply(ROUND_TO);
    }

    private static BigDecimal required(BigDecimal value, String what, Enum<?> key) {
        if (value == null) {
            throw new IllegalStateException("No " + what + " configured for " + key);
        }
        return value;
    }
}
