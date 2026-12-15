package ai.fashionaist.design;

import ai.fashionaist.design.DesignSpec.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PriceEstimatorTest {

    private final PriceEstimator estimator = new PriceEstimator(new PricingProperties(
            Map.of(Garment.GOWN, bd(4500), Garment.LEHENGA, bd(7500)),
            Map.of(Fabric.COTTON, bd(0.8), Fabric.SATIN, bd(1.2)),
            Map.of(EmbellishmentType.FLORAL_EMBROIDERY, bd(1200))));

    @Test
    void basePriceTimesFabricPlusEmbellishments() {
        DesignSpec spec = gown(Fabric.SATIN, List.of(new Embellishment(EmbellishmentType.FLORAL_EMBROIDERY, Zone.BODICE)));
        // 4500 * 1.2 + 1200 = 6600
        assertThat(estimator.estimateInr(spec)).isEqualByComparingTo("6600");
    }

    @Test
    void roundsToNearestFifty() {
        PriceEstimator odd = new PriceEstimator(new PricingProperties(
                Map.of(Garment.GOWN, bd(4510)), Map.of(Fabric.COTTON, bd(1)), Map.of()));
        assertThat(odd.estimateInr(gown(Fabric.COTTON, List.of()))).isEqualByComparingTo("4500");
    }

    @Test
    void failsLoudlyWhenPriceTableIsIncomplete() {
        assertThatThrownBy(() -> estimator.estimateInr(gown(Fabric.VELVET, List.of())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("VELVET");
    }

    static DesignSpec gown(Fabric fabric, List<Embellishment> embellishments) {
        return new DesignSpec(1, Garment.GOWN, Silhouette.A_LINE, Neckline.SWEETHEART, Sleeves.CAP,
                Length.FLOOR, Waistline.NATURAL, fabric, new Palette("#F4C2C2", "#C0C0C0"),
                embellishments, null, new Source(SourceKind.BLANK, null, null));
    }

    private static BigDecimal bd(double v) {
        return BigDecimal.valueOf(v);
    }
}
